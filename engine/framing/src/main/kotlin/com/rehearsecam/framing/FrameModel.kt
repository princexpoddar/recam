package com.rehearsecam.framing

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.core.LandmarkSmoother
import com.rehearsecam.core.UserFrame
import com.rehearsecam.core.VisibilityHysteresis
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.contains
import com.rehearsecam.core.overlapFraction

/** Where an out-of-frame point left, in image terms. NONE: it is inside the frame but not visible (occluded). */
enum class ImageEdge { LEFT, RIGHT, TOP, BOTTOM, NONE }

/** A required point that is currently out of frame. */
data class OutPoint(val index: Int, val edge: ImageEdge)

/**
 * Everything the rules need about one frame (report Fig. 1, "Frame model"). Built by [FrameModeler];
 * never holds pixels.
 */
data class FrameModel(
    val obs: FrameObs,
    val subjectPresent: Boolean,
    /** 1€-smoothed pose landmarks (null when nobody is detected). */
    val pose: List<Lm>?,
    /** Per landmark: visible (with hysteresis) and inside the frame. All false when nobody is detected. */
    val pointIn: BooleanArray,
    /** Required points that are out of frame, with the edge they left by. */
    val requiredOut: List<OutPoint>,
    /** Bounding box of the required points that are in frame (HUD envelope). */
    val envelope: NormRect?,
    val safeRegion: NormRect,
    /** All in-frame required points lie inside the safe region, and none is out. */
    val requiredInSafe: Boolean,
    /** For each keep-clear label, the fraction of its region the subject covers. */
    val keepClearOverlap: Map<String, Float>,
    /** Face luminance averaged over the last second (null while no face was seen in that time). */
    val faceLumaAvg: Float?,
    val userFrame: UserFrame,
) {
    val tNanos: Long get() = obs.tNanos
}

/**
 * Turns the FrameObs stream into [FrameModel]s for one profile. Stateful (smoothing, hysteresis, averages):
 * use one instance per session and feed frames in time order.
 */
class FrameModeler(
    private val spec: ProfileSpec,
    private val keepClear: Map<String, NormRect> = emptyMap(),
    private val userFrameOverride: UserFrame? = null,
    private val lumaWindowNanos: Long = 1_000_000_000L,
    /** An occluded point this close to an edge is attributed to that edge. */
    private val edgeSnap: Float = 0.08f,
) {
    private val smoother = LandmarkSmoother(33)
    private val hysteresis = VisibilityHysteresis(33)
    private val lumaWindow = ArrayDeque<Pair<Long, Float>>()
    private val safeRegion = spec.margins.safeRegion()

    fun update(obs: FrameObs): FrameModel {
        val tSec = obs.tNanos / 1e9
        if (spec.tracksObject) {
            val box = obs.objectBox
            return FrameModel(obs, box != null, null, BooleanArray(33), emptyList(), box, safeRegion,
                box != null && safeRegion.contains(box), emptyMap(), obs.objectLuma, userFrameOverride ?: UserFrame.forCamera(obs.frontCamera))
        }
        val raw = obs.pose
        if (raw == null && spec.customShot && spec.required.isNotEmpty()) {
            val box = when {
                BodyParts.FACE.containsAll(spec.required) -> obs.face?.box
                BodyParts.HANDS.containsAll(spec.required) -> {
                    val visible = obs.hands.filter { if (it.isLeft) spec.required.any(BodyParts.LEFT_HAND::contains)
                        else spec.required.any(BodyParts.RIGHT_HAND::contains) }
                    val expectBoth = spec.required.any(BodyParts.LEFT_HAND::contains) && spec.required.any(BodyParts.RIGHT_HAND::contains)
                    if (expectBoth && visible.map { it.isLeft }.distinct().size < 2) null
                    else boundingBox(visible.flatMap { it.landmarks })
                }
                else -> null
            }
            if (box != null) return FrameModel(obs,true,null,BooleanArray(33),emptyList(),box,safeRegion,
                safeRegion.contains(box),keepClear.mapValues { it.value.overlapFraction(box) },faceLuma(obs),
                userFrameOverride ?: UserFrame.forCamera(obs.frontCamera))
        }
        val smoothed = smoother.smooth(raw, tSec)
        val visIn = hysteresis.update(raw)

        val pointIn = BooleanArray(33)
        val requiredOut = ArrayList<OutPoint>()
        if (raw != null) {
            for (i in 0 until 33) {
                val p = raw[i]
                pointIn[i] = visIn[i] && inFrame(p.x, p.y)
            }
            for (i in spec.required.sorted()) {
                if (!pointIn[i]) requiredOut += OutPoint(i, edgeOf(raw[i]))
            }
            if (spec.needsHandDetail) addHandDetail(obs, requiredOut)
        }

        val inRequired = if (smoothed == null) emptyList() else spec.required.filter { pointIn[it] }.map { smoothed[it] }
        val envelope = boundingBox(inRequired)
        val requiredInSafe = raw != null && requiredOut.isEmpty() && inRequired.all { safeRegion.contains(it) }

        val subjectBox = obs.subjectMask ?: raw?.let { lms -> boundingBox(lms.filterIndexed { i, _ -> pointIn[i] }) }
        val overlap = keepClear.mapValues { (_, region) -> subjectBox?.let { region.overlapFraction(it) } ?: 0f }

        return FrameModel(
            obs = obs,
            subjectPresent = raw != null,
            pose = smoothed,
            pointIn = pointIn,
            requiredOut = requiredOut,
            envelope = envelope,
            safeRegion = safeRegion,
            requiredInSafe = requiredInSafe,
            keepClearOverlap = overlap,
            faceLumaAvg = faceLuma(obs),
            userFrame = userFrameOverride ?: UserFrame.forCamera(obs.frontCamera),
        )
    }

    /** Sign profile: a detected hand's 21 points must also be in frame; the wrist landmark stands for the hand. */
    private fun addHandDetail(obs: FrameObs, out: MutableList<OutPoint>) {
        for (hand in obs.hands) {
            val outside = hand.landmarks.firstOrNull { !inFrame(it.x, it.y) } ?: continue
            val wrist = if (hand.isLeft) 15 else 16
            if (out.none { it.index == wrist }) out += OutPoint(wrist, edgeOf(outside))
        }
    }

    private fun faceLuma(obs: FrameObs): Float? {
        obs.luma.face?.let { lumaWindow.addLast(obs.tNanos to it) }
        while (lumaWindow.isNotEmpty() && obs.tNanos - lumaWindow.first().first > lumaWindowNanos) lumaWindow.removeFirst()
        if (lumaWindow.isEmpty()) return null
        return lumaWindow.sumOf { it.second.toDouble() }.toFloat() / lumaWindow.size
    }

    private fun edgeOf(p: Lm): ImageEdge {
        // Outside the frame: the edge it crossed, by the largest overshoot.
        val over = listOf(
            ImageEdge.LEFT to -p.x, ImageEdge.RIGHT to p.x - 1f,
            ImageEdge.TOP to -p.y, ImageEdge.BOTTOM to p.y - 1f,
        ).maxBy { it.second }
        if (over.second > 0f) return over.first
        // Inside but invisible: attribute it to an edge only when it is right next to one.
        val near = listOf(
            ImageEdge.LEFT to p.x, ImageEdge.RIGHT to 1f - p.x,
            ImageEdge.TOP to p.y, ImageEdge.BOTTOM to 1f - p.y,
        ).minBy { it.second }
        return if (near.second <= edgeSnap) near.first else ImageEdge.NONE
    }

    private fun inFrame(x: Float, y: Float) = x in 0f..1f && y in 0f..1f
}
