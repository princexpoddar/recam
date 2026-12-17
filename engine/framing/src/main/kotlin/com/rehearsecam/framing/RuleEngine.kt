package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.core.ImageSide
import com.rehearsecam.core.UserSide
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Finding codes. Guidance templates (B4) and the review (B7) key on these strings. */
object FindingCodes {
    const val LIMB_OUT = "LIMB_OUT"
    const val SUBJECT_LOST = "SUBJECT_LOST"
    const val PHONE_MOVED = "PHONE_MOVED"
    const val TILT = "TILT"
    const val LIGHT_DRIFT = "LIGHT_DRIFT"
    const val AUDIO_SILENCE = "AUDIO_SILENCE"
    const val AUDIO_CLIPPING = "AUDIO_CLIPPING"
    const val WIND = "WIND"
    const val KEEP_CLEAR_BLOCKED = "KEEP_CLEAR_BLOCKED"

    // Guidance produced by planners and advisors (B5, B6, B11, ...), not by the Table 7 detectors.
    /** params: metres, side (left/right, user frame). */
    const val SHIFT_X = "SHIFT_X"
    /** params: metres, direction (back/closer). */
    const val DISTANCE = "DISTANCE"
    const val RAISE_PHONE = "RAISE_PHONE"
    const val LOWER_PHONE = "LOWER_PHONE"
    /** params: direction (in/out). */
    const val ZOOMING = "ZOOMING"
    const val CALIBRATE = "CALIBRATE"
    const val REHEARSE = "REHEARSE"
    const val VERIFY = "VERIFY"
    const val BACKLIT = "BACKLIT"
    const val SIDE_SHADOW = "SIDE_SHADOW"
    /** params: tint (orange/green/blue). */
    const val COLOUR_CAST = "COLOUR_CAST"
    const val LOW_LIGHT = "LOW_LIGHT"
    /** params: joint (shoulders/chin/weight/arms/...). */
    const val POSE = "POSE"
    const val READY = "READY"
    /** params: n. */
    const val COUNTDOWN = "COUNTDOWN"
    const val MIC_CLOSER = "MIC_CLOSER"
    const val WIPE_LENS = "WIPE_LENS"
    const val TAKE_DONE = "TAKE_DONE"

    /** Every code the guidance templates must render. */
    val ALL: List<String> = listOf(
        LIMB_OUT, SUBJECT_LOST, PHONE_MOVED, TILT, LIGHT_DRIFT, AUDIO_SILENCE, AUDIO_CLIPPING, WIND, KEEP_CLEAR_BLOCKED,
        SHIFT_X, DISTANCE, RAISE_PHONE, LOWER_PHONE, ZOOMING, CALIBRATE, REHEARSE, VERIFY, BACKLIT, SIDE_SHADOW, COLOUR_CAST,
        LOW_LIGHT, POSE, READY, COUNTDOWN, MIC_CLOSER, WIPE_LENS, TAKE_DONE,
    )

    /** Param set on the first frame a finding reaches a severity level, so speech and logs can be edge-triggered. */
    const val ONSET = "onset"
}

/** Detector thresholds (report Table 7 and Appendix E: initial values, to be tuned on real takes). */
data class RuleThresholds(
    val outLogMs: Long = 300,
    val outAlertMs: Long = 1000,
    val lostAlertMs: Long = 1000,
    val movedDeg: Double = 2.0,
    val tiltDeg: Double = 2.0,
    val tiltAlertMs: Long = 500,
    val lightLow: Float = 0.30f,
    val lightHigh: Float = 0.70f,
    val lightAlertMs: Long = 2000,
    val silenceDb: Float = -50f,
    val silenceAlertMs: Long = 3000,
    val clipFraction: Float = 0.01f,
    val clipAlertMs: Long = 300,
    val windScore: Float = 0.5f,
    val windAlertMs: Long = 2000,
    val keepClearOverlap: Float = 0.30f,
    val keepClearAlertMs: Long = 1000,
)

/**
 * Tracks how long a condition has held and maps that to a level: 0 none, 1 log, 2 alert.
 * A level is reported as an onset the first frame it is reached.
 */
private class Rule(logMs: Long, alertMs: Long) {
    private val logNanos = logMs * 1_000_000L
    private val alertNanos = alertMs * 1_000_000L
    private var since: Long? = null
    private var level = 0
    var onset = false
        private set
    var heldMs = 0L
        private set

    fun update(condition: Boolean, t: Long): Int {
        onset = false
        if (!condition) { since = null; level = 0; heldMs = 0; return 0 }
        val start = since ?: t.also { since = it }
        val held = t - start
        heldMs = held / 1_000_000L
        val newLevel = when {
            held >= alertNanos -> 2
            held >= logNanos -> 1
            else -> 0
        }
        if (newLevel > level) onset = true
        level = newLevel
        return level
    }

    fun reset() { since = null; level = 0; heldMs = 0; onset = false }
}

/**
 * The deterministic rule engine (report §4.2, §5.10). Call [evaluate] once per frame in time order; it returns
 * every finding active on that frame (level-triggered), marking onsets with the [FindingCodes.ONSET] param.
 *
 * Severity: a finding that has persisted past its log threshold is INFO (logged for the review); past its alert
 * threshold it is GUIDANCE, or CRITICAL for a lost subject or a moved phone. During CAPTURE a silent profile
 * (dance, or ShotSpec.silentDuringTake) downgrades every alert to INFO.
 */
class RuleEngine(
    private val spec: ProfileSpec,
    private val silentDuringTake: Boolean = spec.alertPolicy == AlertPolicy.SILENT_REPORT,
    private val th: RuleThresholds = RuleThresholds(),
) {
    private val limbRules = BodyParts.GROUPS.keys.associateWith { Rule(th.outLogMs, th.outAlertMs) }
    private val lost = Rule(th.outLogMs, th.lostAlertMs)
    private val tilt = Rule(th.tiltAlertMs, th.tiltAlertMs)
    private val light = Rule(th.lightAlertMs, th.lightAlertMs)
    private val silence = Rule(th.silenceAlertMs, th.silenceAlertMs)
    private val clipping = Rule(th.clipAlertMs, th.clipAlertMs)
    private val wind = Rule(th.windAlertMs, th.windAlertMs)
    private val keepClear = HashMap<String, Rule>()

    private var lastState: SessionState? = null
    private var acquiredSubject = false
    private var baseRoll: Double? = null
    private var basePitch: Double? = null
    private var moved = false
    private var movedOnsetPending = false

    fun evaluate(m: FrameModel, state: SessionState): List<Finding> {
        onStateChange(state)
        val t = m.tNanos
        val out = ArrayList<Finding>()
        val silent = silentDuringTake && state == SessionState.CAPTURE

        fun emit(code: String, rule: Rule?, level: Int, alertPriority: Priority, params: Map<String, String>) {
            if (level == 0) return
            val severity = if (level == 1 || silent) Priority.INFO else alertPriority
            val held = if (rule != null) params + ("heldMs" to "${rule.heldMs}") else params
            val p = if (rule?.onset == true) held + (FindingCodes.ONSET to "true") else held
            out += Finding(code, severity, p)
        }

        // ---- Subject and body parts ----
        val framingActive = state in FRAMING_STATES
        if (m.subjectPresent) acquiredSubject = true
        val waitingForSubject = spec.customShot && state == SessionState.SETUP && !acquiredSubject
        val lostLevel = lost.update(framingActive && !waitingForSubject && !m.subjectPresent, t)
        emit(FindingCodes.SUBJECT_LOST, lost, lostLevel, Priority.CRITICAL, mapOf("heldMs" to "${lost.heldMs}", "subject" to if (spec.tracksObject) "product" else "person"))

        val outByGroup = m.requiredOut.groupBy { BodyParts.groupOf(it.index) }
        for ((group, rule) in limbRules) {
            val pts = outByGroup[group]
            val level = rule.update(framingActive && m.subjectPresent && pts != null, t)
            if (level == 0 || pts == null) continue
            emit(FindingCodes.LIMB_OUT, rule, level, Priority.GUIDANCE, limbParams(m, group, pts.map { it.edge }, rule.heldMs))
        }

        // ---- Phone ----
        val imu = m.obs.imu
        if (state in MOTION_STATES) {
            if (baseRoll == null) { baseRoll = imu.rollDeg.toDouble(); basePitch = imu.pitchDeg.toDouble() }
            val rot = max(abs(imu.rollDeg - baseRoll!!), abs(imu.pitchDeg - basePitch!!))
            if (!moved && (rot > th.movedDeg || imu.shock)) { moved = true; movedOnsetPending = true }
            if (moved) {
                val params = mutableMapOf("deg" to fmt("%.1f", rot), "shock" to "${imu.shock}")
                if (movedOnsetPending) params[FindingCodes.ONSET] = "true"
                movedOnsetPending = false
                out += Finding(FindingCodes.PHONE_MOVED, if (silent) Priority.INFO else Priority.CRITICAL, params)
            }
        }
        val tiltLevel = tilt.update(state in LEVEL_STATES && abs(imu.rollDeg) > th.tiltDeg, t)
        emit(FindingCodes.TILT, tilt, tiltLevel, Priority.GUIDANCE, mapOf("deg" to "${abs(imu.rollDeg).roundToInt()}"))

        // ---- Light ----
        val luma = m.faceLumaAvg
        val drift = luma != null && (luma < th.lightLow || luma > th.lightHigh)
        val lightLevel = light.update(framingActive && drift, t)
        if (luma != null) {
            emit(FindingCodes.LIGHT_DRIFT, light, lightLevel, Priority.GUIDANCE,
                mapOf("direction" to if (luma < th.lightLow) "dark" else "bright", "luma" to fmt("%.2f", luma)))
        }

        // ---- Audio (only analysed while recording) ----
        val audio = m.obs.audio
        val recording = state == SessionState.CAPTURE && audio != null
        val silLevel = silence.update(recording && spec.speechExpected && audio!!.rmsDb < th.silenceDb, t)
        if (audio != null) emit(FindingCodes.AUDIO_SILENCE, silence, silLevel, Priority.GUIDANCE, mapOf("db" to fmt("%.0f", audio.rmsDb)))
        val clipLevel = clipping.update(recording && audio!!.clippedFraction > th.clipFraction, t)
        if (audio != null) emit(FindingCodes.AUDIO_CLIPPING, clipping, clipLevel, Priority.GUIDANCE, mapOf("fraction" to fmt("%.3f", audio.clippedFraction)))
        val windScore = audio?.labels?.get("Wind") ?: 0f
        val windLevel = wind.update(recording && windScore > th.windScore, t)
        emit(FindingCodes.WIND, wind, windLevel, Priority.GUIDANCE, mapOf("score" to fmt("%.2f", windScore)))

        // ---- Keep-clear regions ----
        for ((label, overlap) in m.keepClearOverlap) {
            val rule = keepClear.getOrPut(label) { Rule(th.keepClearAlertMs, th.keepClearAlertMs) }
            val level = rule.update(framingActive && overlap > th.keepClearOverlap, t)
            emit(FindingCodes.KEEP_CLEAR_BLOCKED, rule, level, Priority.GUIDANCE, mapOf("label" to label, "overlap" to fmt("%.2f", overlap)))
        }
        return out
    }

    /** Forget the phone baseline, e.g. after the user re-mounts the phone. */
    fun rebaseline() {
        baseRoll = null; basePitch = null; moved = false; movedOnsetPending = false
    }

    private fun onStateChange(state: SessionState) {
        val prev = lastState
        lastState = state
        if (prev == state) return
        // Entering the motion-watching states fresh (not ARMED → CAPTURE) takes a new phone baseline.
        val continuing = prev in MOTION_STATES && state in MOTION_STATES
        if (!continuing) rebaseline()
        // Persistence restarts with each state so that, e.g., rehearsal excursions do not carry into the take.
        if (!continuing) {
            limbRules.values.forEach { it.reset() }
            lost.reset(); light.reset(); keepClear.values.forEach { it.reset() }
        }
        tilt.reset(); silence.reset(); clipping.reset(); wind.reset()
    }

    private fun limbParams(m: FrameModel, group: String, edges: List<ImageEdge>, heldMs: Long): Map<String, String> {
        val labelledLeft = group.startsWith("left_")
        val part = when {
            group.startsWith("left_") || group.startsWith("right_") -> {
                val side = m.userFrame.bodySide(labelledLeft)
                (if (side == UserSide.LEFT) "left_" else "right_") + group.substringAfter('_')
            }
            else -> group
        }
        val edge = edges.firstOrNull { it != ImageEdge.NONE } ?: ImageEdge.NONE
        val side = when (edge) {
            ImageEdge.LEFT -> m.userFrame.userSide(ImageSide.LEFT).name.lowercase()
            ImageEdge.RIGHT -> m.userFrame.userSide(ImageSide.RIGHT).name.lowercase()
            ImageEdge.TOP -> "top"
            ImageEdge.BOTTOM -> "bottom"
            ImageEdge.NONE -> "hidden"
        }
        return mapOf("part" to part, "side" to side, "heldMs" to "$heldMs")
    }

    private companion object {
        val FRAMING_STATES = setOf(SessionState.SETUP, SessionState.ARMED, SessionState.CAPTURE)
        val MOTION_STATES = setOf(SessionState.ARMED, SessionState.CAPTURE)
        val LEVEL_STATES = setOf(SessionState.PREFLIGHT, SessionState.SETUP, SessionState.ARMED)
    }
}

/** Locale-independent number formatting for finding params (no decimal commas). */
private fun fmt(pattern: String, v: Number): String = String.format(java.util.Locale.ROOT, pattern, v)
