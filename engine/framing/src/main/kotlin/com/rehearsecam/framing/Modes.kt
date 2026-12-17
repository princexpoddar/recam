package com.rehearsecam.framing

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.CaptureMode
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.core.Persistence
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.height
import kotlin.math.hypot

/** Profiles whose output is photos rather than video (smart zoom, smart shutter, photo modes). */
object ShotKind {
    fun isPhoto(p: Profile) = p == Profile.TRAVEL || p == Profile.PRODUCT
}

data class ModeThresholds(
    /** Table 6 row 1: scene mean luma below this for [holdMs] with the subject still. */
    val lowLuma: Float = 0.15f,
    /** Leave low-light handling once the scene is brighter than this for [holdMs]. */
    val lowLumaExit: Float = 0.20f,
    /** Row 2: more than this fraction of highlights … */
    val hdrHigh: Float = 0.03f,
    /** … and more than this fraction of shadows clipped. */
    val hdrLow: Float = 0.10f,
    /** Row 3: single subject taller than this fraction of the frame. */
    val bokehHeight: Float = 0.5f,
    /** Subject still: mean speed of the hips and shoulders below this (frame heights per second). */
    val stillSpeed: Float = 0.05f,
    /** Row 5: phone static when gyro magnitude stays below this (rad/s). */
    val staticGyro: Float = 0.02f,
    val holdMs: Long = 1000,
)

/**
 * Scene-aware modes (report §5.5, Table 6). A transparent policy over scene statistics and the profile; each
 * condition must hold [ModeThresholds.holdMs] before the mode changes, and nothing changes during a take.
 * When the device lacks a mode ([DeviceProfile.modes]) the fallback column applies.
 *
 * | Condition                         | Photo        | Video                    | Fallback                         |
 * |-----------------------------------|--------------|--------------------------|----------------------------------|
 * | luma < 0.15 for 1 s, subject still| NIGHT        | LowLightBoost, 30 fps cap| exposure + "find more light"     |
 * | > 3 % highlights, > 10 % shadows  | HDR          | HDR if supported         | meter on face, advise turning    |
 * | one subject > 0.5 of the frame    | BOKEH        | —                        | none (software blur is P2)       |
 * | uncertain / mixed                 | AUTO         | default                  | NONE                             |
 * | phone static                      | —            | stabilisation off        | —  (see [stabilisation])         |
 * | dance profile                     | —            | 60 fps if supported      | 30 fps                           |
 * | face retouch                      | off          | —                        | user opt-in                      |
 */
class ModePolicy(
    private val profile: Profile,
    private val device: DeviceProfile,
    val photo: Boolean = ShotKind.isPhoto(profile),
    /** A travel shot with a landmark to keep clear is not a portrait: no background blur. */
    hasKeepClear: Boolean = false,
    private val th: ModeThresholds = ModeThresholds(),
    private val objectOnly: Boolean = false,
) {
    private val bokehEligible = !objectOnly && (profile == Profile.PRODUCT || (profile == Profile.TRAVEL && !hasKeepClear))
    private val holdNs = th.holdMs * 1_000_000L
    private val darkStill = Persistence(holdNs)
    private val bright = Persistence(holdNs)
    private val moving = Persistence(holdNs)
    private val hdr = Persistence(holdNs)
    private val hdrOff = Persistence(holdNs)
    private val bokeh = Persistence(holdNs)
    private val bokehOff = Persistence(holdNs)
    private val static = Persistence(holdNs)

    private var lowLight = false
    private var highContrast = false
    private var bigSubject = false
    private var started = false
    private var lastHips: Triple<Float, Float, Long>? = null
    private var speed = 0f

    /** The photo mode in effect (photo shots only). */
    var mode: CaptureMode = CaptureMode.NONE
        private set
    var lowLightBoost = false
        private set
    var fps: Int = 0
        private set

    /**
     * Video stabilisation wanted (Table 6 row 5: off while the phone is static, to avoid its crop).
     * The camera applies the last requested value when it binds for recording.
     */
    var stabilisation = true
        private set

    /** Face retouch stays off (authenticity for auditions); only the user can turn it on. */
    val faceRetouch: Boolean = false

    /** Commands for this frame, and fallback advice (as findings) while a fallback is active. */
    data class Result(val camera: List<CameraCommand>, val findings: List<Finding>)

    fun update(obs: FrameObs, state: SessionState): Result {
        val t = obs.tNanos
        updateSpeed(obs)
        val still = if (objectOnly) obs.objectBox != null && !obs.imu.shock && obs.imu.gyroMag < th.staticGyro else obs.pose != null && speed < th.stillSpeed
        val l = obs.luma

        // Latches with hysteresis: enter and leave only after the condition has held for holdMs.
        if (darkStill.update(l.global < th.lowLuma && still, t)) lowLight = true
        val isBright = bright.update(l.global > th.lowLumaExit, t)
        val isMoving = moving.update(photo && !still, t)
        if (lowLight && (isBright || isMoving)) lowLight = false

        if (hdr.update(l.clippedHigh > th.hdrHigh && l.clippedLow > th.hdrLow, t)) highContrast = true
        if (hdrOff.update(l.clippedHigh <= th.hdrHigh * 0.7f || l.clippedLow <= th.hdrLow * 0.7f, t)) highContrast = false

        val h = subjectHeight(obs)
        if (bokeh.update(bokehEligible && h != null && h > th.bokehHeight, t)) bigSubject = true
        if (bokehOff.update(h == null || h < th.bokehHeight - 0.05f, t)) bigSubject = false

        val wantStabilisation = !static.update(obs.imu.gyroMag < th.staticGyro && !obs.imu.shock, t)

        val camera = ArrayList<CameraCommand>(3)
        val findings = ArrayList<Finding>(1)
        val adviceSeverity = if (state == SessionState.CAPTURE) Priority.INFO else Priority.GUIDANCE
        val canChange = state != SessionState.CAPTURE

        if (photo) {
            val wanted = when {
                lowLight -> CaptureMode.NIGHT
                highContrast -> CaptureMode.HDR
                bigSubject -> CaptureMode.BOKEH
                else -> CaptureMode.AUTO
            }
            val applied = if (wanted in device.modes) wanted else if (CaptureMode.AUTO in device.modes) CaptureMode.AUTO else CaptureMode.NONE
            if (canChange && (applied != mode || !started)) { mode = applied; camera += CameraCommand.SetMode(applied) }
            if (wanted == CaptureMode.HDR && applied != CaptureMode.HDR) findings += hdrFallback(obs, adviceSeverity, camera)
        } else {
            val wantFps = when {
                lowLight -> 30
                profile == Profile.DANCE && device.supports60fps -> 60
                else -> 30
            }
            if (canChange && (lowLight != lowLightBoost || !started)) { lowLightBoost = lowLight; camera += CameraCommand.LowLightBoost(lowLight) }
            if (canChange && wantFps != fps) { fps = wantFps; camera += CameraCommand.SetFps(wantFps) }
            if (canChange && (!started || stabilisation != wantStabilisation)) {
                stabilisation = wantStabilisation
                camera += CameraCommand.SetStabilisation(stabilisation)
            }
            if (highContrast) {
                if (CaptureMode.HDR in device.modes) {
                    if (canChange && mode != CaptureMode.HDR) { mode = CaptureMode.HDR; camera += CameraCommand.SetMode(CaptureMode.HDR) }
                } else {
                    findings += hdrFallback(obs, adviceSeverity, camera)
                }
            } else if (canChange && mode == CaptureMode.HDR) {
                mode = CaptureMode.NONE; camera += CameraCommand.SetMode(CaptureMode.NONE)
            }
        }
        started = started || canChange
        return Result(camera, findings)
    }

    private var hdrMetered = false

    /** HDR fallback: meter on the face once, and advise turning (the BACKLIT wording). */
    private fun hdrFallback(obs: FrameObs, severity: Priority, camera: MutableList<CameraCommand>): Finding {
        val face = if (objectOnly) obs.objectBox else obs.face?.box
        if (!hdrMetered && face != null) { camera += CameraCommand.MeterOn(face); hdrMetered = true }
        return Finding(FindingCodes.BACKLIT, severity, mapOf("reason" to "high_contrast"))
    }

    private fun updateSpeed(obs: FrameObs) {
        val p = obs.pose ?: run { lastHips = null; speed = Float.MAX_VALUE; return }
        val idx = intArrayOf(11, 12, 23, 24)
        val x = idx.map { p[it].x }.average().toFloat()
        val y = idx.map { p[it].y }.average().toFloat()
        val last = lastHips
        lastHips = Triple(x, y, obs.tNanos)
        if (last == null) { speed = 0f; return }
        val dt = (obs.tNanos - last.third) / 1e9f
        if (dt <= 0f) return
        val v = hypot(x - last.first, y - last.second) / dt
        speed = if (speed == Float.MAX_VALUE) v else 0.7f * speed + 0.3f * v
    }

    private fun subjectHeight(obs: FrameObs): Float? {
        if (objectOnly) return obs.objectBox?.height
        if (profile == Profile.PRODUCT) obs.subjectMask?.let { return it.height }
        val pts = obs.pose?.filter { it.visibility >= 0.5f } ?: return null
        return boundingBox(pts)?.height
    }
}
