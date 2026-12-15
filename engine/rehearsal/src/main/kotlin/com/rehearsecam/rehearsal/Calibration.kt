package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.core.quantile
import kotlin.math.sqrt

/** The upright analysis image: its aspect (width / height) and pixel size, from the device and orientation. */
data class ImageGeom(val aspect: Float, val widthPx: Int, val heightPx: Int) {
    /** Focal length in pixels at zoom [z] (Eq. 8: f_px = z · f_mm · W_px / w_mm, along the sensor's long side). */
    fun focalPx(device: DeviceProfile, z: Float): Double =
        z.toDouble() * device.focalLengthMm * device.analysisWidthPx / device.sensorWidthMm

    companion object {
        /** Analysis frames are 4:3; [landscape] decides which side is the upright width. */
        fun of(device: DeviceProfile, landscape: Boolean): ImageGeom {
            val long = device.analysisWidthPx
            val short = long * 3 / 4
            return if (landscape) ImageGeom(long.toFloat() / short, long, short)
            else ImageGeom(short.toFloat() / long, short, long)
        }
    }
}

/** Named body segments, each measured on both sides where it has two. */
object Segments {
    val PAIRS: Map<String, List<Pair<Int, Int>>> = mapOf(
        "upper_arm" to listOf(11 to 13, 12 to 14),
        "forearm" to listOf(13 to 15, 14 to 16),
        "hand" to listOf(15 to 19, 16 to 20),
        "thigh" to listOf(23 to 25, 24 to 26),
        "shin" to listOf(25 to 27, 26 to 28),
        "foot" to listOf(27 to 31, 28 to 32),
        "shoulder_width" to listOf(11 to 12),
        "hip_width" to listOf(23 to 24),
    )

    /** Typical lengths (metres) for a 1.70 m adult, scaled by height when nothing better is known. */
    val DEFAULT_1_70: Map<String, Float> = mapOf(
        "upper_arm" to 0.30f, "forearm" to 0.27f, "hand" to 0.10f, "thigh" to 0.45f, "shin" to 0.43f,
        "foot" to 0.09f, "shoulder_width" to 0.40f, "hip_width" to 0.28f, "torso" to 0.52f,
    )

    fun defaults(heightM: Float = 1.70f) = BodyCalibration(DEFAULT_1_70.mapValues { it.value * heightM / 1.70f }, heightM)
}

internal fun dist3(a: Lm, b: Lm): Float {
    val dx = a.x - b.x; val dy = a.y - b.y; val dz = a.z - b.z
    return sqrt(dx * dx + dy * dy + dz * dz)
}

internal fun mid(a: Lm, b: Lm) = Lm((a.x + b.x) / 2, (a.y + b.y) / 2, (a.z + b.z) / 2, minOf(a.visibility, b.visibility))

/**
 * Body calibration (report §5.2): from about two seconds of a T-pose, the median metric length of each segment
 * from MediaPipe's world landmarks, and the standing height. Segments whose endpoints are not both visible
 * (image visibility ≥ 0.5) in a frame are skipped for that frame. With no usable frame, typical proportions.
 */
object Calibrator {
    /** Nose-to-ankle height as a fraction of standing height. */
    private const val NOSE_TO_ANKLE_FRACTION = 0.88f

    fun calibrate(frames: List<FrameObs>): BodyCalibration {
        val samples = HashMap<String, MutableList<Float>>()
        val heights = ArrayList<Float>()
        for (f in frames) {
            val img = f.pose ?: continue
            val world = f.poseWorld ?: continue
            fun seen(i: Int) = img[i].visibility >= 0.5f
            for ((name, pairs) in Segments.PAIRS) for ((a, b) in pairs) {
                if (seen(a) && seen(b)) samples.getOrPut(name) { ArrayList() } += dist3(world[a], world[b])
            }
            if (seen(11) && seen(12) && seen(23) && seen(24)) {
                samples.getOrPut("torso") { ArrayList() } += dist3(mid(world[11], world[12]), mid(world[23], world[24]))
            }
            if (seen(0) && seen(27) && seen(28)) {
                heights += dist3(world[0], mid(world[27], world[28])) / NOSE_TO_ANKLE_FRACTION
            }
        }
        val height = if (heights.isEmpty()) 1.70f else quantile(heights, 0.5)
        val defaults = Segments.defaults(height).segmentsM
        val measured = samples.mapValues { quantile(it.value, 0.5) }
        return BodyCalibration(defaults + measured, height)
    }
}
