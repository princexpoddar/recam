package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.core.Margins
import com.rehearsecam.core.UserFrame
import com.rehearsecam.core.UserSide
import com.rehearsecam.core.cx
import com.rehearsecam.core.cy
import com.rehearsecam.core.height
import com.rehearsecam.core.quantile
import com.rehearsecam.core.translate
import com.rehearsecam.core.width
import com.rehearsecam.core.zoomRect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Vertical advice when the envelope sits too high or too low for the safe region. */
enum class PhoneHeight { OK, RAISE, LOWER }

/** The result of Eq. 6–7 plus the lateral shift (report §5.3). Distances in metres. */
data class OptimisedFraming(
    val zoom: Float,
    val stepBackM: Double,
    /** Signed shift in the image the subject must make (positive = toward image right), as a fraction of width. */
    val imageDx: Float,
    val shiftM: Double,
    /** Which way the user moves, in their own frame; null when the shift is negligible. */
    val shiftSide: UserSide?,
    val phone: PhoneHeight,
    /** Vertical image shift the phone-height change should produce (positive = subject appears lower). */
    val imageDy: Float,
    /** Where the envelope should end up once zoom, distance and shift are applied. */
    val predictedEnvelope: NormRect,
    /** The distance estimate the plan used. */
    val distanceM: Double,
)

object FramingOptimiser {
    /** Shifts below this are not worth asking for (Units.NEGLIGIBLE_M). */
    private const val MIN_SHIFT_M = 0.15

    /** Vertical misplacement (fraction of height) that triggers phone-height advice. */
    private const val VERTICAL_SLACK = 0.03f

    /**
     * Fits [envelope] (seen at zoom [zoom]) into the safe region of [margins]:
     * s = max(w_E / (1 − m_l − m_r), h_E / (1 − m_t − m_b)) (Eq. 6), z* = z / s clamped to the device range;
     * when even the widest zoom is too tight by s′ = s · z_min / z, step back D(s′ − 1) (Eq. 7).
     * Then centre the envelope horizontally by asking the user to move, and vertically by phone-height advice.
     */
    fun optimise(
        envelope: NormRect,
        margins: Margins,
        zoom: Float,
        device: DeviceProfile,
        geom: ImageGeom,
        distanceM: Double,
        userFrame: UserFrame,
    ): OptimisedFraming {
        val safe = margins.safeRegion()
        val s = max(envelope.width / (1f - margins.left - margins.right), envelope.height / (1f - margins.top - margins.bottom))
        val target = zoom / s
        val newZoom = target.coerceIn(device.zoomMin, device.zoomMax)
        var stepBack = 0.0
        var e = zoomRect(envelope, newZoom / zoom)
        if (target < device.zoomMin) {
            val sPrime = s * device.zoomMin / zoom
            stepBack = distanceM * (sPrime - 1.0)
            // Stepping back shrinks the subject about the image centre by 1 / s′.
            e = zoomRect(e, 1f / sPrime)
        }
        val newDistance = distanceM + stepBack

        // Lateral: move the envelope centre onto the safe-region centre.
        val dx = safe.cx - e.cx
        val metresPerWidth = geom.widthPx * newDistance / geom.focalPx(device, newZoom)
        val shiftM = abs(dx) * metresPerWidth
        val shift = shiftM >= MIN_SHIFT_M
        if (shift) e = e.translate(dx, 0f)

        // Vertical: the phone has to move (the user cannot).
        val phone = when {
            e.y0 < safe.y0 - VERTICAL_SLACK && e.y1 < safe.y1 -> PhoneHeight.RAISE
            e.y1 > safe.y1 + VERTICAL_SLACK && e.y0 > safe.y0 -> PhoneHeight.LOWER
            else -> PhoneHeight.OK
        }
        val dy = if (phone != PhoneHeight.OK) safe.cy - e.cy else 0f
        e = e.translate(0f, dy)

        return OptimisedFraming(
            zoom = newZoom,
            stepBackM = stepBack,
            imageDx = if (shift) dx else 0f,
            shiftM = if (shift) shiftM else 0.0,
            shiftSide = if (shift) userFrame.moveDirection(dx) else null,
            phone = phone,
            imageDy = dy,
            predictedEnvelope = e,
            distanceM = distanceM,
        )
    }

    /**
     * Subject distance (Eq. 8): D ≈ f_px · L / l_px, with L the metric shoulder-to-ankle length from the world
     * landmarks and l_px its image length; the median over frames and both sides. Null without a usable frame.
     */
    fun estimateDistance(frames: List<FrameObs>, device: DeviceProfile, geom: ImageGeom): Double? {
        val ds = ArrayList<Float>()
        for (f in frames) {
            val img = f.pose ?: continue
            val world = f.poseWorld ?: continue
            for ((sh, an) in listOf(11 to 27, 12 to 28)) {
                if (img[sh].visibility < 0.5f || img[an].visibility < 0.5f) continue
                val lPx = hypot(((img[sh].x - img[an].x) * geom.widthPx).toDouble(), ((img[sh].y - img[an].y) * geom.heightPx).toDouble())
                if (lPx < 1.0) continue
                val l = dist3(world[sh], world[an]).toDouble()
                ds += (geom.focalPx(device, f.zoomRatio) * l / lPx).toFloat()
            }
        }
        return if (ds.isEmpty()) null else quantile(ds, 0.5).toDouble()
    }
}
