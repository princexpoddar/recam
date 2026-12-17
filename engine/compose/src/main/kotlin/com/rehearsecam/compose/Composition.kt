package com.rehearsecam.compose

import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.core.UserFrame
import com.rehearsecam.core.area
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.cx
import com.rehearsecam.core.intersect
import com.rehearsecam.core.overlapFraction
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.ProfileSpec
import com.rehearsecam.rehearsal.ImageGeom
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

/** The seven composition features of Eq. 9, each in [0, 1] (1 = best). */
data class CompositionFeatures(
    /** (i) Required parts inside the safe region (fraction). */
    val inSafe: Float,
    /** (ii) Subject height fraction near the profile's target. */
    val height: Float,
    /** (iii) Eye line or body axis near a thirds line. */
    val thirds: Float,
    /** (iv) Headroom 5–12 % of the frame height. */
    val headroom: Float,
    /** (v) No frame edge within ±3 % of a joint (knees, elbows, wrists, ankles). */
    val joints: Float,
    /** (vi) Leading room in the direction of gaze or motion. */
    val leading: Float,
    /** (vii) Keep-clear regions neither covered by the subject nor pushed out of frame. */
    val keepClear: Float,
) {
    fun toList() = listOf(inSafe, height, thirds, headroom, joints, leading, keepClear)
}

/** Weights w_j of Eq. 9 and the shift cost λ (per unit of image width). Tune on the labelled photo set (§7). */
data class CompositionWeights(
    val inSafe: Float = 3.0f,
    val height: Float = 2.0f,
    val thirds: Float = 1.0f,
    val headroom: Float = 1.0f,
    val joints: Float = 1.0f,
    val leading: Float = 0.5f,
    val keepClear: Float = 2.0f,
    val lambda: Float = 3.0f,
) {
    fun toList() = listOf(inSafe, height, thirds, headroom, joints, leading, keepClear)
    val sum: Float get() = toList().sum()
}

/**
 * Scores a frame's composition (report §5.4). Landmarks are given in image coordinates; [score] is Σ w_j φ_j / Σ w_j
 * in [0, 1], so it can also feed φ_comp in the burst ranking (Eq. 12).
 */
class CompositionScorer(
    private val spec: ProfileSpec,
    val keepClear: Map<String, NormRect> = emptyMap(),
    val weights: CompositionWeights = CompositionWeights(),
) {
    /** Target subject height fraction: portrait ≈ 0.7, full body with a landmark ≈ 0.45 (§5.4). */
    val targetHeight: Float = when {
        spec.profile == Profile.TRAVEL && keepClear.isNotEmpty() -> 0.45f
        spec.profile == Profile.TRAVEL || spec.profile == Profile.PRODUCT || spec.profile == Profile.TALK -> 0.70f
        else -> 0.60f
    }

    /**
     * Features for [pose] (33 image landmarks), with [keepClearNow] the keep-clear regions as they would appear,
     * [direction] +1 / −1 for gaze or motion toward image right / left (0 for none).
     */
    fun features(pose: List<Lm>, keepClearNow: Map<String, NormRect> = keepClear, direction: Int = 0): CompositionFeatures {
        val safe = spec.margins.safeRegion()
        val visible = pose.withIndex().filter { it.value.visibility >= VIS }
        val required = spec.required.map { pose[it] }
        val inSafe = if (required.isEmpty()) 1f else required.count { it.visibility >= VIS && it.x in safe.x0..safe.x1 && it.y in safe.y0..safe.y1 } / required.size.toFloat()

        val included = required.filter { it.visibility >= VIS }
        val top = if (0 in spec.required) headTop(pose) else included.minOfOrNull { it.y } ?: .5f
        val bottom = included.maxOfOrNull { it.y } ?: top
        val h = (bottom - top).coerceAtLeast(0f)
        val height = gauss(h - targetHeight, 0.12f)

        val eyeY = (pose[2].y + pose[5].y) / 2f
        val axisX = (pose[11].x + pose[12].x + pose[23].x + pose[24].x) / 4f
        val thirds = maxOf(
            gauss(eyeY - 1f / 3f, 0.06f),
            maxOf(gauss(axisX - 1f / 3f, 0.06f), gauss(axisX - 2f / 3f, 0.06f)),
        )

        val headroom = when {
            top in 0.05f..0.12f -> 1f
            top < 0.05f -> gauss(top - 0.05f, 0.04f)
            else -> gauss(top - 0.12f, 0.04f)
        }

        val near = JOINTS.count { i ->
            if (i !in spec.required) return@count false
            val p = pose[i]
            listOf(p.x, 1f - p.x, p.y, 1f - p.y).any { abs(it) <= EDGE_BAND }
        }
        val joints = 1f - near / JOINTS.size.toFloat()

        val leading = if (direction == 0) 1f else {
            val ahead = if (direction > 0) 1f - axisX else axisX
            gauss(ahead - 0.62f, 0.15f)
        }

        val body = boundingBox(visible.map { it.value })?.let { it.copy(y0 = minOf(it.y0, top)) }
        val keepScore = if (keepClear.isEmpty()) 1f else keepClear.keys.minOf { label ->
            val r = keepClearNow[label] ?: return@minOf 0f
            val outside = if (r.area <= 0f) 0f else 1f - (r.intersect(FULL)?.area ?: 0f) / r.area
            val covered = if (body == null) 0f else r.overlapFraction(body)
            (1f - covered - outside).coerceIn(0f, 1f)
        }
        return CompositionFeatures(inSafe, height, thirds, headroom, joints, leading, keepScore)
    }

    fun score(f: CompositionFeatures): Float = weights.toList().zip(f.toList()).sumOf { (w, v) -> (w * v).toDouble() }.toFloat() / weights.sum

    /** φ_comp for one frame as it is (no zoom, no shift). */
    fun score(obs: FrameObs): Float = obs.pose?.let { score(features(it, keepClear, direction(obs, null))) } ?: 0f

    companion object {
        const val VIS = 0.5f
        const val EDGE_BAND = 0.03f
        /** Elbows, wrists, knees, ankles. */
        val JOINTS = intArrayOf(13, 14, 15, 16, 25, 26, 27, 28)
        private val FULL = NormRect(0f, 0f, 1f, 1f)

        fun gauss(d: Float, s: Float) = exp(-(d / s) * (d / s))

        /** Top of the head: above the nose by about half the nose-to-shoulder distance. */
        fun headTop(pose: List<Lm>): Float {
            val shoulderY = (pose[11].y + pose[12].y) / 2f
            return pose[0].y - 0.55f * (shoulderY - pose[0].y)
        }

        /** Gaze (nose off the face-box centre) or, failing that, motion since [prev]: +1 image right, −1 left, 0 none. */
        fun direction(obs: FrameObs, prev: FrameObs?): Int {
            val pose = obs.pose ?: return 0
            val face = obs.face?.box
            if (face != null && face.x1 > face.x0) {
                val yaw = (pose[0].x - face.cx) / (face.x1 - face.x0)
                if (yaw > 0.08f) return 1
                if (yaw < -0.08f) return -1
            }
            val pp = prev?.pose ?: return 0
            val dt = (obs.tNanos - prev.tNanos) / 1e9f
            if (dt <= 0f) return 0
            val vx = ((pose[23].x + pose[24].x) - (pp[23].x + pp[24].x)) / 2f / dt
            return if (vx > 0.03f) 1 else if (vx < -0.03f) -1 else 0
        }
    }
}

/** The best (zoom, shift) and what applying it means. */
data class SmartZoomResult(
    val zoom: Float,
    /** Wanted subject displacement in the image after zooming (positive = toward image right). */
    val imageDx: Float,
    /** Normalised Eq. 9 cost C / Σw of the chosen candidate and of the frame as it is. */
    val score: Float,
    val currentScore: Float,
    val features: CompositionFeatures,
    /** The user's move in metres and its direction (null when no move is needed). */
    val shiftM: Float,
    val shiftFinding: Finding?,
) {
    val gain: Float get() = score - currentScore
}

/**
 * Smart zoom (report §5.4, Eq. 9): evaluates candidate zoom ratios within device limits and, for each, subject
 * placements reachable by a small user shift; picks the maximum of C(z, Δx) = Σ w_j φ_j − λ|Δx|.
 * Zooming by k about the optical centre maps p ↦ (p − ½)k + ½.
 */
class SmartZoom(
    private val scorer: CompositionScorer,
    private val device: DeviceProfile,
    private val landscape: Boolean,
    private val candidates: List<Float> = listOf(0.6f, 0.8f, 1f, 1.25f, 1.5f, 2f, 3f),
    private val shifts: List<Float> = (-4..4).map { it * 0.05f },
    /** Person height for spoken distances (calibrated height when known). */
    var heightM: Float = 1.70f,
) {
    fun search(obs: FrameObs, prev: FrameObs? = null): SmartZoomResult? {
        val pose = obs.pose ?: return null
        val z0 = obs.zoomRatio
        val dir = CompositionScorer.direction(obs, prev)
        val w = scorer.weights
        val current = scorer.score(scorer.features(pose, transformKeep(1f), dir))
        var best: Triple<Float, Float, Float>? = null // zoom, dx, cost
        var bestF: CompositionFeatures? = null
        val zooms = (candidates + z0).filter { it in device.zoomMin..device.zoomMax }.distinct()
        for (z in zooms) {
            val k = z / z0
            for (dx in shifts) {
                val moved = pose.map { Lm((it.x - 0.5f) * k + 0.5f + dx, (it.y - 0.5f) * k + 0.5f, it.z, it.visibility) }
                val f = scorer.features(moved, transformKeep(k), dir)
                val cost = scorer.score(f) - w.lambda * abs(dx) / w.sum
                val b = best
                // Prefer the current zoom on ties, then smaller shifts.
                if (b == null || cost > b.third + 1e-6f || (abs(cost - b.third) <= 1e-6f && z == z0)) {
                    best = Triple(z, dx, cost); bestF = f
                }
            }
        }
        val (z, dx, cost) = best ?: return null
        val shiftM = metresFor(pose, dx, z / z0)
        val side = UserFrame.forCamera(obs.frontCamera).moveDirection(dx)
        val finding = if (side == null || shiftM < 0.15f) null else Finding(
            FindingCodes.SHIFT_X, Priority.GUIDANCE,
            mapOf("metres" to String.format(Locale.ROOT, "%.2f", shiftM), "side" to side.name.lowercase()),
        )
        return SmartZoomResult(z, dx, cost, current, bestF!!, shiftM, finding)
    }

    /** Keep-clear regions are fixed in the scene: zooming moves them, the subject's shift does not. */
    private fun transformKeep(k: Float): Map<String, NormRect> = scorer.keepClear.mapValues { (_, r) ->
        NormRect((r.x0 - 0.5f) * k + 0.5f, (r.y0 - 0.5f) * k + 0.5f, (r.x1 - 0.5f) * k + 0.5f, (r.y1 - 0.5f) * k + 0.5f)
    }

    /** Image-width fraction [dx] (after zooming by [k]) in metres at the subject: W_m = aspect · H_m / h_img. */
    private fun metresFor(pose: List<Lm>, dx: Float, k: Float): Float {
        val ankles = (pose[27].y + pose[28].y) / 2f
        val hImg = ((ankles - pose[0].y) / 0.88f).coerceAtLeast(0.05f) * k
        val aspect = ImageGeom.of(device, landscape).aspect
        return abs(dx) * aspect * heightM / hImg
    }
}
