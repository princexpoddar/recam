package com.rehearsecam.framing

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.core.Persistence
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.clampToFrame
import com.rehearsecam.core.cx
import com.rehearsecam.core.cy
import com.rehearsecam.core.expand
import com.rehearsecam.core.union
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Closed-loop exposure (report §5.6, Eq. 10): every [periodMs], with face luminance Y outside [bandLow, bandHigh],
 * e ← clamp(e + clip(round(κ (Y* − Y) / Δ_EV), −1, 1), e_min, e_max). At most one device step per period, so the
 * picture never visibly pumps. Inside the band the compensation holds. The controller tracks the compensation it
 * commanded (FrameObs does not report it) and assumes the camera applies each command.
 */
class ExposureController(
    private val device: DeviceProfile,
    private val target: Float = 0.50f,
    private val bandLow: Float = 0.45f,
    private val bandHigh: Float = 0.55f,
    /** EV per unit of luminance error. */
    private val kappa: Float = 2.0f,
    private val periodMs: Long = 300,
) {
    var steps: Int = 0
        private set
    private var lastUpdate: Long? = null

    /** Returns a command when the compensation changes on this frame. */
    fun update(faceLuma: Float?, tNanos: Long): CameraCommand.SetExposureSteps? {
        val y = faceLuma ?: return null
        val last = lastUpdate
        if (last != null && tNanos - last < periodMs * 1_000_000L) return null
        lastUpdate = tNanos
        if (y in bandLow..bandHigh) return null
        val raw = (kappa * (target - y) / device.evStepSize).roundToInt().coerceIn(-1, 1)
        val next = (steps + raw).coerceIn(device.evMin, device.evMax)
        if (next == steps) return null
        steps = next
        return CameraCommand.SetExposureSteps(steps)
    }

    fun reset() { steps = 0; lastUpdate = null }
}

/**
 * Metering region (report §5.6): AE/AF on the face, hands or object per profile, re-sent when the region's centre
 * moves more than [moveFraction] of the frame width.
 */
class MeteringTracker(private val target: MeterTarget, private val moveFraction: Float = 0.10f) {
    private var lastBox: NormRect? = null

    fun update(obs: FrameObs): CameraCommand.MeterOn? {
        val box = region(obs) ?: return null
        val last = lastBox
        if (last != null && abs(box.cx - last.cx) <= moveFraction && abs(box.cy - last.cy) <= moveFraction) return null
        lastBox = box
        return CameraCommand.MeterOn(box)
    }

    private fun region(obs: FrameObs): NormRect? {
        val face = obs.face?.box
        val hands = boundingBox(obs.hands.flatMap { it.landmarks })
        val r = when (target) {
            MeterTarget.FACE -> face
            MeterTarget.HANDS -> hands ?: face
            MeterTarget.FACE_AND_HANDS -> if (face != null && hands != null) face.union(hands) else face ?: hands
            MeterTarget.OBJECT -> obs.subjectMask ?: hands ?: face
        } ?: return null
        // A little context around the region, kept inside the frame.
        return r.expand(0.02f, 0.02f).clampToFrame()
    }
}

/** Thresholds for the lighting advisor (report §5.6). Chroma is centred on 0 (Cb, Cr in [−0.5, 0.5]). */
data class LightingThresholds(
    val backlightDiff: Float = 0.25f,
    val backlightFaceMax: Float = 0.35f,
    val sideShadowRatio: Float = 1.8f,
    /** Skin-tone locus: face chroma outside this box is a colour cast. */
    val skinCb: ClosedFloatingPointRange<Float> = -0.20f..0.02f,
    val skinCr: ClosedFloatingPointRange<Float> = 0.00f..0.20f,
    val lowLightGlobal: Float = 0.15f,
    val persistMs: Long = 1000,
)

/**
 * Diagnoses light the camera cannot fix (report §5.6): backlight, side shadow, colour cast, low light.
 * Each needs to persist [LightingThresholds.persistMs]. Advice is GUIDANCE before the take and INFO during it.
 */
class LightingAdvisor(private val th: LightingThresholds = LightingThresholds()) {
    private val backlit = Persistence.ms(th.persistMs)
    private val shadow = Persistence.ms(th.persistMs)
    private val cast = Persistence.ms(th.persistMs)
    private val dark = Persistence.ms(th.persistMs)

    fun evaluate(obs: FrameObs, state: SessionState): List<Finding> {
        val l = obs.luma
        val t = obs.tNanos
        val severity = if (state == SessionState.CAPTURE) Priority.INFO else Priority.GUIDANCE
        val out = ArrayList<Finding>()
        val face = l.face

        if (backlit.update(face != null && l.background - face > th.backlightDiff && face < th.backlightFaceMax, t)) {
            out += Finding(FindingCodes.BACKLIT, severity)
        }
        val lh = l.faceLeftHalf
        val rh = l.faceRightHalf
        val ratio = if (lh != null && rh != null && lh > 0f && rh > 0f) maxOf(lh / rh, rh / lh) else 1f
        if (shadow.update(ratio > th.sideShadowRatio, t)) out += Finding(FindingCodes.SIDE_SHADOW, severity)

        val cb = obs.chroma.faceCb
        val cr = obs.chroma.faceCr
        val tint = if (cb == null || cr == null || (cb in th.skinCb && cr in th.skinCr)) null else tintOf(cb, cr)
        if (cast.update(tint != null, t) && tint != null) out += Finding(FindingCodes.COLOUR_CAST, severity, mapOf("tint" to tint))

        if (dark.update(l.global < th.lowLightGlobal, t)) out += Finding(FindingCodes.LOW_LIGHT, severity)
        return out
    }

    private fun tintOf(cb: Float, cr: Float): String = when {
        cr > th.skinCr.endInclusive || cb < th.skinCb.start -> "orange"
        cb > th.skinCb.endInclusive -> "blue"
        else -> "green"
    }

    fun reset() { backlit.reset(); shadow.reset(); cast.reset(); dark.reset() }
}
