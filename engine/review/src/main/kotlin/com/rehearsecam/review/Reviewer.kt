package com.rehearsecam.review

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Issue
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.FrameModeler
import com.rehearsecam.framing.Profiles
import com.rehearsecam.framing.RuleEngine
import java.util.Locale

/**
 * SecondTake review (report §5.11). From a take's logged FrameObs: (i) per-check scores, (ii) the detector
 * events merged into timestamped issue intervals, (iii) the requirement preset, and (iv) a recommendation:
 * a full retake for single-take submissions, replacement segments for editable content. All numbers come from
 * here, never from the LLM (which may only rephrase the summary, Track A's A11).
 */
class Reviewer(
    private val shot: ShotSpec,
    private val lang: Lang = Lang.EN,
    /** Intervals of the same issue closer than this are merged. */
    private val mergeGapMs: Long = 500,
    /** Remove the walk-in and walk-to-phone before reviewing (B12). */
    private val autoTrim: Boolean = true,
) {
    private val profile = Profiles.forShot(shot)
    val preset: Preset? = if (shot.customReview && shot.preset == null) null else Presets.resolve(shot.preset, shot.profile)

    /** The last trim, with its reasons (B12). */
    var lastTrim: Trim? = null
        private set

    /**
     * Reviews the trimmed part of [recording] (walk-in and walk-to-phone removed, §5.12). Issue times and the in- and
     * out-points are milliseconds from the start of the recording, so a tap can seek the original video.
     */
    fun review(recording: List<FrameObs>): TakeReport {
        if (recording.isEmpty()) return TakeReport(emptyMap(), emptyList(), preset?.let { false }, text(Rec.Empty), 0, 0, 0f)
        val t0 = recording.first().tNanos
        val frameNs = if (recording.size > 1) recording[1].tNanos - t0 else 66_666_667L
        val trim = (if (autoTrim && !shot.tracksObject) AutoTrim().trim(recording) else Trim(0, (recording.last().tNanos - t0 + frameNs) / 1_000_000L, "off", "off"))
            .also { lastTrim = it }
        val take = recording.filter { val ms = (it.tNanos - t0) / 1_000_000L; ms >= trim.inMs && ms < trim.outMs }
            .ifEmpty { recording }
        val durationMs = trim.outMs - trim.inMs

        // Re-run the deterministic frame model and rules over the take, exactly as live.
        val modeler = FrameModeler(profile, keepClear = shot.keepClear)
        val rules = RuleEngine(profile, silentDuringTake = true, th = com.rehearsecam.framing.RuleThresholds(tiltDeg = shot.levelMode.toleranceDegrees))
        val counts = HashMap<String, Int>()
        val audioFrames = take.count { it.audio != null }
        val events = ArrayList<Pair<Long, Finding>>() // (nanos since start, finding)

        for (obs in take) {
            val m = modeler.update(obs)
            fun pass(check: String, ok: Boolean) { if (ok) counts.merge(check, 1, Int::plus) }
            pass(Checks.REQUIRED, m.subjectPresent && (if (shot.tracksObject) m.requiredInSafe else m.requiredOut.isEmpty()))
            pass(Checks.FULL_BODY, m.subjectPresent && m.pointIn.all { it })
            pass(Checks.FEET, m.subjectPresent && FEET.all { m.pointIn[it] })
            pass(Checks.FACE, obs.face != null)
            pass(Checks.HANDS, obs.hands.size == 2 && obs.hands.all { h -> h.landmarks.all { it.x in 0f..1f && it.y in 0f..1f } })
            pass(Checks.EXPOSURE, (if (shot.tracksObject) obs.objectLuma else obs.luma.face)?.let { it in 0.30f..0.70f } ?: false)
            val eyes = obs.face?.let { f -> minOf(f.leftEyeOpen ?: 1f, f.rightEyeOpen ?: 1f) } ?: 1f
            pass(Checks.QUALITY, obs.sharpness >= 60f && eyes >= 0.5f)
            obs.audio?.let { a -> pass(Checks.AUDIO, a.rmsDb > -50f && a.clippedFraction <= 0.01f) }
            val findings = rules.evaluate(m, SessionState.CAPTURE)
            pass(Checks.STEADY, findings.none { it.code == FindingCodes.PHONE_MOVED })
            for (f in findings) events += (obs.tNanos - t0) to f
        }

        val n = take.size.toFloat()
        val scores = LinkedHashMap<String, Float>()
        for (c in listOf(Checks.REQUIRED, Checks.FULL_BODY, Checks.FEET, Checks.FACE, Checks.HANDS, Checks.EXPOSURE, Checks.STEADY, Checks.QUALITY)) {
            scores[c] = (counts[c] ?: 0) / n
        }
        if (shot.customReview && preset == null) {
            for (unused in listOf(Checks.FULL_BODY, Checks.FEET, Checks.FACE, Checks.HANDS)) scores.remove(unused)
        }
        if (audioFrames > 0) scores[Checks.AUDIO] = (counts[Checks.AUDIO] ?: 0) / audioFrames.toFloat()

        val issues = mergeIssues(events, frameNs)
        val orientation = recording.firstOrNull()?.recordedLandscape ?: shot.landscape
        val failures = preset?.let { presetFailures(it, scores, durationMs, orientation) } ?: emptyList()
        val presetPassed = preset?.let { failures.isEmpty() }
        val graded = issues.map { if (it.severity != Priority.CRITICAL && failures.isNotEmpty() && it.code in FAILING_CODES) it.copy(severity = Priority.CRITICAL) else it }

        val takeScore = takeScore(scores)
        val rec = recommend(graded, failures)
        return TakeReport(scores, graded, presetPassed, text(rec), trim.inMs, trim.outMs, takeScore)
    }

    /** Checks that fail the preset, as human-readable keys. */
    fun presetFailures(p: Preset, scores: Map<String, Float>, durationMs: Long, landscape: Boolean = shot.landscape): List<String> {
        val out = ArrayList<String>()
        for ((check, min) in p.minFractions) if ((scores[check] ?: 0f) < min) out += check
        if (p.landscape != null && p.landscape != landscape) out += "orientation"
        if (p.maxDurationS != null && durationMs > p.maxDurationS * 1000L) out += "duration"
        if (p.minAudioOk != null && scores[Checks.AUDIO]?.let { it < p.minAudioOk } == true) out += Checks.AUDIO
        return out
    }

    /**
     * Merges per-frame findings into intervals per (code, part, label). A finding is reported only after its
     * persistence threshold, so the interval start is back-dated by the finding's heldMs.
     */
    private fun mergeIssues(events: List<Pair<Long, Finding>>, frameNs: Long): List<Issue> {
        data class Key(val code: String, val part: String?, val label: String?)
        val open = LinkedHashMap<Key, Issue>()
        val done = ArrayList<Issue>()
        for ((tNs, f) in events.sortedBy { it.first }) {
            val key = Key(f.code, f.params["part"], f.params["label"])
            val tMs = Math.round(tNs / 1e6)
            val start = tMs - (f.params["heldMs"]?.toLongOrNull() ?: 0L)
            val end = Math.round((tNs + frameNs) / 1e6)
            val sev = severityOf(f)
            val cur = open[key]
            if (cur != null && start - cur.endMs <= mergeGapMs) {
                open[key] = cur.copy(endMs = maxOf(cur.endMs, end), severity = maxSeverity(cur.severity, sev))
            } else {
                cur?.let { done += it }
                open[key] = Issue(start.coerceAtLeast(0), end, f.code, key.part ?: key.label, sev)
            }
        }
        done += open.values
        return done.sortedWith(compareBy({ it.startMs }, { it.code }))
    }

    private fun severityOf(f: Finding) = when (f.code) {
        FindingCodes.SUBJECT_LOST, FindingCodes.PHONE_MOVED -> Priority.CRITICAL
        else -> Priority.GUIDANCE
    }

    private fun maxSeverity(a: Priority, b: Priority) = if (a.ordinal <= b.ordinal) a else b

    private fun takeScore(s: Map<String, Float>): Float {
        val compliance = s[Checks.REQUIRED] ?: 0f
        val exposure = s[Checks.EXPOSURE] ?: 0f
        val audio = s[Checks.AUDIO] ?: 1f
        val steady = s[Checks.STEADY] ?: 0f
        val quality = s[Checks.QUALITY] ?: 0f
        return 0.45f * compliance + 0.2f * exposure + 0.15f * audio + 0.1f * steady + 0.1f * quality
    }

    // ---------------------------------------------------------------- recommendation

    private sealed interface Rec {
        data object Empty : Rec
        data object Good : Rec
        data class Retake(val worst: Issue?, val failures: List<String>) : Rec
        data class Replace(val segments: List<Issue>) : Rec
    }

    private fun recommend(issues: List<Issue>, failures: List<String>): Rec {
        val serious = issues.filter { it.severity != Priority.INFO }
        val single = preset?.singleTake ?: true
        return when {
            failures.isEmpty() && serious.isEmpty() -> Rec.Good
            single && failures.isNotEmpty() -> Rec.Retake(serious.maxByOrNull { it.endMs - it.startMs }, failures)
            !single -> Rec.Replace(serious.ifEmpty { issues })
            else -> Rec.Good // single take, preset passed, only minor issues
        }
    }

    private fun text(r: Rec): String = when (lang) {
        Lang.EN -> when (r) {
            Rec.Empty -> "Nothing was recorded."
            Rec.Good -> "Looks good. No retake needed."
            is Rec.Retake -> "Full retake recommended: " + (r.worst?.let { describeEn(it) } ?: "the take does not meet ${preset?.name ?: "the requirements"} (${r.failures.joinToString()})") + "."
            is Rec.Replace -> "Re-record " + r.segments.take(3).joinToString(", ") { "${clock(it.startMs)}–${clock(it.endMs)}" } + "."
        }
        Lang.HI -> when (r) {
            Rec.Empty -> "कुछ रिकॉर्ड नहीं हुआ।"
            Rec.Good -> "सब ठीक है। दोबारा रिकॉर्ड करने की ज़रूरत नहीं।"
            is Rec.Retake -> "पूरा दोबारा रिकॉर्ड कीजिए: " + (r.worst?.let { "${clock(it.startMs)} पर ${secs(it)} सेकंड की समस्या" } ?: "ज़रूरी शर्तें पूरी नहीं हुईं") + "।"
            is Rec.Replace -> "ये हिस्से दोबारा रिकॉर्ड कीजिए: " + r.segments.take(3).joinToString(", ") { "${clock(it.startMs)}–${clock(it.endMs)}" } + "।"
        }
    }

    private fun describeEn(i: Issue): String {
        val what = when (i.code) {
            FindingCodes.LIMB_OUT -> "${(i.part ?: "body").replace('_', ' ')} out of frame"
            FindingCodes.SUBJECT_LOST -> "you left the frame"
            FindingCodes.PHONE_MOVED -> "the phone moved"
            FindingCodes.LIGHT_DRIFT -> "the light changed"
            FindingCodes.AUDIO_SILENCE -> "no sound"
            FindingCodes.AUDIO_CLIPPING -> "the sound clipped"
            FindingCodes.WIND -> "wind noise"
            FindingCodes.KEEP_CLEAR_BLOCKED -> "the ${i.part ?: "background"} was blocked"
            else -> i.code.lowercase().replace('_', ' ')
        }
        return "$what for ${secs(i)} s at ${clock(i.startMs)}"
    }

    private fun secs(i: Issue) = String.format(Locale.ROOT, "%.1f", (i.endMs - i.startMs) / 1000.0)

    private fun clock(ms: Long): String = String.format(Locale.ROOT, "%d:%02d", ms / 60_000, (ms / 1000) % 60)

    private companion object {
        val FEET = listOf(27, 28, 29, 30, 31, 32)
        /** Issue codes that can fail a framing preset. */
        val FAILING_CODES = setOf(FindingCodes.LIMB_OUT, FindingCodes.SUBJECT_LOST, FindingCodes.AUDIO_SILENCE, FindingCodes.AUDIO_CLIPPING)
    }
}
