package com.rehearsecam.harness.synthetic

import com.rehearsecam.contracts.AudioObs
import com.rehearsecam.contracts.ChromaStats
import com.rehearsecam.contracts.FaceObs
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Gesture
import com.rehearsecam.contracts.HandObs
import com.rehearsecam.contracts.ImuObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.LumaStats
import com.rehearsecam.contracts.NormRect
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Maps metres to normalised image coordinates.
 * [scale] is normalised image *height* per metre; [aspect] is width / height of the analysis image (640×480 = 4/3).
 */
data class CameraModel(
    val centerX: Double = 0.5,
    val hipY: Double = 0.52,
    val scale: Double = 0.46,
    val aspect: Double = 4.0 / 3.0,
    val zoomRatio: Float = 1f,
    val frontCamera: Boolean = false,
) {
    companion object {
        const val NOMINAL_DISTANCE_M = 3.5
    }

    /**
     * The view after the subject walks [m] metres toward the phone, from a nominal [NOMINAL_DISTANCE_M]: the image
     * scales about the optical centre by D / (D − m).
     */
    fun approached(m: Double): CameraModel {
        if (m == 0.0) return this
        val g = NOMINAL_DISTANCE_M / (NOMINAL_DISTANCE_M - m).coerceAtLeast(0.3)
        return copy(centerX = 0.5 + (centerX - 0.5) * g, hipY = 0.5 + (hipY - 0.5) * g, scale = scale * g)
    }

    /** Image point for a world point, optionally rotated by the phone's roll about the image centre. */
    fun project(p: V, rollDeg: Double = 0.0): Pair<Double, Double> {
        val x = centerX + p.x * scale / aspect
        val y = hipY - p.y * scale
        if (rollDeg == 0.0) return x to y
        // Rotate in a square (aspect-corrected) space so the rotation is rigid on screen.
        val r = rollDeg * PI / 180.0
        val dx = (x - 0.5) * aspect
        val dy = y - 0.5
        val rx = dx * cos(r) - dy * sin(r)
        val ry = dx * sin(r) + dy * cos(r)
        return (0.5 + rx / aspect) to (0.5 + ry)
    }
}

/** Lighting of a scene. Chroma is the face ROI mean (Cb, Cr) centred on 0; skin sits near (−0.05, 0.08). */
enum class Scene(val luma: LumaStats, val sharpness: Float, val chroma: ChromaStats = ChromaStats(faceCb = -0.05f, faceCr = 0.08f)) {
    NORMAL(LumaStats(global = 0.48f, face = 0.50f, background = 0.46f, faceLeftHalf = 0.50f, faceRightHalf = 0.49f, clippedHigh = 0.01f, clippedLow = 0.02f), 150f),
    DARK(LumaStats(global = 0.07f, face = 0.09f, background = 0.06f, faceLeftHalf = 0.09f, faceRightHalf = 0.09f, clippedHigh = 0.00f, clippedLow = 0.45f), 35f),
    BACKLIT(LumaStats(global = 0.60f, face = 0.22f, background = 0.78f, faceLeftHalf = 0.22f, faceRightHalf = 0.21f, clippedHigh = 0.06f, clippedLow = 0.12f), 110f),
    /** Light from the subject's left only: one half of the face much brighter. */
    SIDE_LIT(LumaStats(global = 0.42f, face = 0.43f, background = 0.40f, faceLeftHalf = 0.62f, faceRightHalf = 0.24f, clippedHigh = 0.01f, clippedLow = 0.05f), 140f),
    /** Warm tungsten bulb: strong orange cast on the face. */
    WARM_CAST(LumaStats(global = 0.47f, face = 0.49f, background = 0.45f, faceLeftHalf = 0.49f, faceRightHalf = 0.48f, clippedHigh = 0.01f, clippedLow = 0.02f), 145f,
        ChromaStats(faceCb = -0.30f, faceCr = 0.28f)),
}

/** What the scripted scenario says about one instant. */
data class FrameSpec(
    /** Null means the subject is not in view (pose model finds no one). */
    val pose: BodyPose?,
    val scene: Scene = Scene.NORMAL,
    val rollDeg: Double = 0.3,
    val pitchDeg: Double = -1.0,
    val gyroMag: Double = 0.01,
    val shock: Boolean = false,
    val gesture: Gesture = Gesture.NONE,
    val audio: AudioObs? = AudioObs(rmsDb = -28f, clippedFraction = 0f, labels = mapOf("Speech" to 0.7f)),
    /** Metres the subject has walked toward the phone (the image grows about the optical centre). */
    val approachM: Double = 0.0,
)

/** A generated take: what the phone would log, plus the noise-free true image landmarks for checking estimators. */
class SyntheticTake(
    val name: String,
    val frames: List<FrameObs>,
    /** Per frame, the true 33 image landmarks (null while the subject is out of view). */
    val truth: List<List<Lm>?>,
)

/**
 * Turns a scripted [Scenario] into a deterministic list of [FrameObs].
 * Out-of-frame landmarks keep their (true) coordinates but get low visibility, as MediaPipe does.
 */
class SyntheticGenerator(
    private val fps: Double = 15.0,
    private val noise: Double = 0.002,
    private val seed: Long = 42L,
) {
    fun generate(s: Scenario): SyntheticTake {
        val rnd = Random(seed xor s.name.hashCode().toLong())
        val n = (s.durationS * fps).roundToLong().toInt()
        val frames = ArrayList<FrameObs>(n)
        val truth = ArrayList<List<Lm>?>(n)
        for (i in 0 until n) {
            val t = i / fps
            val spec = s.script(t)
            val (frame, trueLms) = frame(i, t, s, spec, rnd)
            frames += frame
            truth += trueLms
        }
        return SyntheticTake(s.name, frames, truth)
    }

    private fun frame(i: Int, t: Double, s: Scenario, spec: FrameSpec, rnd: Random): Pair<FrameObs, List<Lm>?> {
        val cam = s.camera.approached(spec.approachM)
        // Roll seen in the image is the phone roll relative to the level baseline.
        val imageRoll = spec.rollDeg - 0.3
        val pose = spec.pose
        var poseLms: List<Lm>? = null
        var worldLms: List<Lm>? = null
        var trueLms: List<Lm>? = null
        var hands: List<HandObs> = emptyList()
        var face: FaceObs? = null

        if (pose != null) {
            val j = worldJoints(s.body, pose)
            trueLms = j.body.map { p ->
                val (x, y) = cam.project(p, imageRoll)
                Lm(r4(x), r4(y), 0f, 1f)
            }
            poseLms = j.body.map { p ->
                val (x, y) = cam.project(p, imageRoll)
                val nx = x + rnd.nextGaussian() * noise
                val ny = y + rnd.nextGaussian() * noise
                Lm(r4(nx), r4(ny), 0f, visibility(nx, ny, rnd))
            }
            // MediaPipe world landmarks: metres, hip-centred, y pointing down.
            worldLms = j.body.mapIndexed { i, p ->
                Lm(r3(p.x - j.root.x), r3(-(p.y - j.root.y)), r3(j.depth[i]), 1f)
            }
            if (s.withHands) hands = hands(j, cam, imageRoll, spec.gesture, rnd)
            face = face(j, s.body, cam, imageRoll)
        }

        val frame = FrameObs(
            tNanos = (t * 1e9).roundToLong(),
            zoomRatio = cam.zoomRatio,
            frontCamera = cam.frontCamera,
            pose = poseLms,
            poseWorld = worldLms,
            hands = hands,
            face = face,
            luma = if (face == null) spec.scene.luma.copy(face = null, faceLeftHalf = null, faceRightHalf = null) else spec.scene.luma,
            chroma = if (face == null) ChromaStats(null, null) else spec.scene.chroma,
            sharpness = r1(spec.scene.sharpness + rnd.nextGaussian() * 3.0),
            imu = ImuObs(
                rollDeg = r2(spec.rollDeg + rnd.nextGaussian() * 0.05),
                pitchDeg = r2(spec.pitchDeg + rnd.nextGaussian() * 0.05),
                gyroMag = r3(spec.gyroMag + kotlin.math.abs(rnd.nextGaussian()) * 0.005),
                shock = spec.shock,
            ),
            audio = spec.audio,
            subjectMask = poseLms?.let { bbox(it) },
        )
        return frame to trueLms
    }

    private fun hands(j: Joints, cam: CameraModel, roll: Double, gesture: Gesture, rnd: Random): List<HandObs> =
        j.hands.mapIndexedNotNull { idx, h ->
            val lms = h.map { p ->
                val (x, y) = cam.project(p, roll)
                val nx = x + rnd.nextGaussian() * noise
                val ny = y + rnd.nextGaussian() * noise
                Lm(r4(nx), r4(ny), 0f, visibility(nx, ny, rnd))
            }
            // The hand detector only finds a hand whose wrist is in view.
            if (!inFrame(lms[0].x.toDouble(), lms[0].y.toDouble())) null
            else HandObs(lms, isLeft = idx == 0, gesture = gesture, gestureScore = if (gesture == Gesture.NONE) 0f else 0.85f)
        }

    private fun face(j: Joints, b: Body, cam: CameraModel, roll: Double): FaceObs? {
        val nose = j.body[Bp.NOSE]
        val half = V(0.085 * b.scale, 0.12 * b.scale)
        val (x0, y0) = cam.project(nose + V(-half.x, half.y + 0.02 * b.scale), roll)
        val (x1, y1) = cam.project(nose + V(half.x, -half.y + 0.02 * b.scale), roll)
        val box = NormRect(r4(minOf(x0, x1)), r4(minOf(y0, y1)), r4(maxOf(x0, x1)), r4(maxOf(y0, y1)))
        // The face detector needs most of the face in view.
        val cx = (box.x0 + box.x1) / 2.0
        val cy = (box.y0 + box.y1) / 2.0
        if (!inFrame(cx, cy)) return null
        return FaceObs(box, leftEyeOpen = 0.9f, rightEyeOpen = 0.9f)
    }

    private fun visibility(x: Double, y: Double, rnd: Random): Float =
        if (inFrame(x, y)) r2(0.93 + rnd.nextGaussian() * 0.02).coerceIn(0.6f, 0.99f)
        else r2(0.08 + kotlin.math.abs(rnd.nextGaussian()) * 0.03)

    private fun bbox(lms: List<Lm>): NormRect {
        val vis = lms.filter { it.visibility >= 0.5f }
        if (vis.isEmpty()) return NormRect(0f, 0f, 0f, 0f)
        return NormRect(
            vis.minOf { it.x }.coerceIn(0f, 1f), vis.minOf { it.y }.coerceIn(0f, 1f),
            vis.maxOf { it.x }.coerceIn(0f, 1f), vis.maxOf { it.y }.coerceIn(0f, 1f),
        )
    }

    private fun inFrame(x: Double, y: Double) = x in 0.0..1.0 && y in 0.0..1.0
}

private fun r1(v: Double) = ((v * 10).roundToLong() / 10.0).toFloat()
private fun r2(v: Double) = ((v * 100).roundToLong() / 100.0).toFloat()
private fun r3(v: Double) = ((v * 1000).roundToLong() / 1000.0).toFloat()
private fun r4(v: Double) = ((v * 10000).roundToLong() / 10000.0).toFloat()
