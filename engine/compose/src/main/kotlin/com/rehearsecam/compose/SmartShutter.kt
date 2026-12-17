package com.rehearsecam.compose

import com.rehearsecam.contracts.Gesture
import com.rehearsecam.framing.FrameModel
import kotlin.math.hypot

data class ShutterThresholds(
    /** All conditions must hold this long (§5.7). */
    val holdMs: Long = 300,
    /** Victory gesture held this long takes a photo (§5.8). */
    val gestureHoldMs: Long = 700,
    val gestureScore: Float = 0.6f,
    /** Both eyes at least this open (eye openness from face landmarks, 0..1). */
    val eyesOpen: Float = 0.5f,
    /** Mean landmark speed below this (frame heights per second). */
    val maxSpeed: Float = 0.08f,
    val minSharpness: Float = 60f,
    /** No new trigger for this long after firing (the burst is being taken). */
    val refractoryMs: Long = 3000,
)

/**
 * Smart shutter (report §5.7): fires when, for 300 ms, all hold: pose similarity ≥ threshold (when a pose template is
 * active), required parts inside the safe region, both eyes open, subject motion below a threshold and sharpness above
 * one. Or when the user holds the Victory gesture for 0.7 s.
 */
class SmartShutter(private val th: ShutterThresholds = ShutterThresholds()) {
    enum class Why { AUTO, GESTURE }
    data class Decision(val fire: Boolean, val why: Why? = null, val failing: List<String> = emptyList())

    private var allSince: Long? = null
    private var victorySince: Long? = null
    private var lastFire: Long? = null
    private var prevPose: List<com.rehearsecam.contracts.Lm>? = null
    private var prevT = 0L

    /**
     * [poseOk] is the pose coach's verdict (null when no template is active). With [auto] false only the gesture
     * can fire (before the user has armed the shutter).
     */
    fun update(model: FrameModel, poseOk: Boolean? = null, auto: Boolean = true): Decision {
        val obs = model.obs
        val t = obs.tNanos
        val box = model.envelope
        val speed = if (model.pose == null && box != null) boxSpeed(box,t,model.obs.imu.gyroMag) else speed(model.pose,t)
        prevPose = model.pose; prevT = t
        val failing = conditions(model, poseOk, speed)

        val victory = obs.hands.any { it.gesture == Gesture.VICTORY && it.gestureScore >= th.gestureScore }
        victorySince = if (victory) victorySince ?: t else null
        allSince = if (failing.isEmpty()) allSince ?: t else null

        val cooling = lastFire?.let { t - it < th.refractoryMs * 1_000_000L } ?: false
        if (cooling) return Decision(false, failing = failing)
        val why = when {
            victorySince?.let { t - it >= th.gestureHoldMs * 1_000_000L } == true -> Why.GESTURE
            auto && allSince?.let { t - it >= th.holdMs * 1_000_000L } == true -> Why.AUTO
            else -> null
        } ?: return Decision(false, failing = failing)
        lastFire = t; allSince = null; victorySince = null
        return Decision(true, why)
    }

    fun reset() { allSince = null; victorySince = null; lastFire = null; prevPose = null; previousBox = null }

    private var previousBox: com.rehearsecam.contracts.NormRect? = null
    private fun boxSpeed(box: com.rehearsecam.contracts.NormRect, t: Long, gyro: Float): Float? {
        val previous = previousBox
        previousBox = box
        if (previous == null || t <= prevT) return null
        val delta = maxOf(kotlin.math.abs(box.x0-previous.x0), kotlin.math.abs(box.y0-previous.y0),
            kotlin.math.abs(box.x1-previous.x1), kotlin.math.abs(box.y1-previous.y1))
        return maxOf(gyro, delta / ((t-prevT)/1e9f))
    }

    private fun conditions(m: FrameModel, poseOk: Boolean?, speed: Float?): List<String> {
        val out = ArrayList<String>(5)
        if (poseOk == false) out += "pose"
        if (!m.subjectPresent || !m.requiredInSafe) out += "framing"
        val face = m.obs.face.takeIf { m.obs.objectBox == null }
        val l = face?.leftEyeOpen
        val r = face?.rightEyeOpen
        if (l != null && r != null && minOf(l, r) < th.eyesOpen) out += "eyes"
        if (speed == null || speed > th.maxSpeed) out += "motion"
        if (m.obs.sharpness < th.minSharpness) out += "sharpness"
        return out
    }

    /** Mean speed of the visible smoothed landmarks (frame heights per second); null on the first frame. */
    private fun speed(a: List<com.rehearsecam.contracts.Lm>?, t: Long): Float? {
        if (a == null) return null
        val b = prevPose ?: return null
        val dt = (t - prevT) / 1e9f
        if (dt <= 0f) return null
        val idx = (0 until 33).filter { a[it].visibility >= 0.5f && b[it].visibility >= 0.5f }
        if (idx.isEmpty()) return null
        return idx.map { hypot(a[it].x - b[it].x, a[it].y - b[it].y) }.average().toFloat() / dt
    }
}
