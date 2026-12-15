package com.rehearsecam.harness.eval

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.height
import com.rehearsecam.core.quantile
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.harness.SessionIo
import com.rehearsecam.review.Reviewer
import java.io.File
import java.io.PrintStream
import java.util.Locale

/** One labelled session loaded from disk. */
class LabelledSession(val name: String, val frames: List<FrameObs>, val labels: SessionLabels)

/** Table 11 metrics that can be computed from session logs and labels. */
data class EvalMetrics(
    val sessions: Int,
    val compliantTakes: Int,
    val detectedEvents: Int,
    val truePositiveEvents: Int,
    val labelledEvents: Int,
    val recalledEvents: Int,
    /** Median subject height fraction in compliant takes, or null with none. */
    val subjectScale: Double?,
    val byCondition: Map<String, Pair<Int, Int>>,
) {
    val compliantRate: Double get() = if (sessions == 0) 0.0 else compliantTakes.toDouble() / sessions
    val precision: Double? get() = if (detectedEvents == 0) null else truePositiveEvents.toDouble() / detectedEvents
    val recall: Double? get() = if (labelledEvents == 0) null else recalledEvents.toDouble() / labelledEvents
}

/**
 * Computes the log-derived rows of Table 11 (report §7.3) for a folder of labelled sessions:
 * compliant-take rate, out-of-frame detection precision / recall (detector events longer than 500 ms against
 * labelled out-of-frame intervals, event level), and subject scale.
 */
object Metrics {
    /** Detector events shorter than this are not counted (Table 11: "events > 500 ms"). */
    const val MIN_EVENT_MS = 500L

    fun load(dir: File): List<LabelledSession> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
            val lf = SessionLabels.fileFor(f)
            if (!lf.isFile) null else LabelledSession(f.nameWithoutExtension, SessionIo.read(f), SessionLabels.read(lf))
        }

    fun compute(sessions: List<LabelledSession>): EvalMetrics {
        var detected = 0; var tp = 0; var labelled = 0; var recalled = 0
        val scales = ArrayList<Float>()
        val byCondition = HashMap<String, Pair<Int, Int>>()
        for (s in sessions) {
            val shot = ShotSpec(s.labels.profile, emptyList(), emptyMap(), landscape = true)
            val events = Reviewer(shot, autoTrim = false).review(s.frames).issues
                .filter { it.code == FindingCodes.LIMB_OUT || it.code == FindingCodes.SUBJECT_LOST }
                .filter { it.endMs - it.startMs > MIN_EVENT_MS }
                .map { it.startMs to it.endMs }
                .let(::mergeOverlapping)
            val labelEvents = labelIntervals(s.labels.outOfFrameSeconds)
            detected += events.size
            tp += events.count { e -> labelEvents.any { overlaps(e, it) } }
            labelled += labelEvents.size
            recalled += labelEvents.count { l -> events.any { overlaps(it, l) } }
            val (c, n) = byCondition[s.labels.condition] ?: (0 to 0)
            byCondition[s.labels.condition] = (c + if (s.labels.compliant) 1 else 0) to (n + 1)
            if (s.labels.compliant) scales += subjectScales(s.frames)
        }
        return EvalMetrics(
            sessions = sessions.size,
            compliantTakes = sessions.count { it.labels.compliant },
            detectedEvents = detected, truePositiveEvents = tp,
            labelledEvents = labelled, recalledEvents = recalled,
            subjectScale = if (scales.isEmpty()) null else quantile(scales, 0.5).toDouble(),
            byCondition = byCondition,
        )
    }

    /** Per-frame subject height fraction (visible pose points). */
    fun subjectScales(frames: List<FrameObs>): List<Float> = frames.mapNotNull { f ->
        f.pose?.filter { it.visibility >= 0.5f }?.let { boundingBox(it)?.height }
    }

    fun print(m: EvalMetrics, out: PrintStream) {
        fun pct(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f %%", it * 100) } ?: "—"
        fun num(v: Double?) = v?.let { String.format(Locale.ROOT, "%.3f", it) } ?: "—"
        out.println("Table 11 metrics over ${m.sessions} labelled sessions")
        out.println("%-24s %-28s %-12s %s".format("Metric", "Result", "Target", "Notes"))
        out.println("%-24s %-28s %-12s %s".format("Compliant-take rate", "${pct(m.compliantRate)} (${m.compliantTakes}/${m.sessions})", ">= 90 % (Full)", "takes with zero labelled out-of-frame seconds"))
        for ((cond, cn) in m.byCondition.toSortedMap()) {
            out.println("%-24s %-28s %-12s %s".format("  condition $cond", "${pct(cn.first.toDouble() / cn.second)} (${cn.first}/${cn.second})", "", ""))
        }
        out.println("%-24s %-28s %-12s %s".format("Out-of-frame precision", "${pct(m.precision)} (${m.truePositiveEvents}/${m.detectedEvents})", ">= 0.90", "detector events > 500 ms vs labels"))
        out.println("%-24s %-28s %-12s %s".format("Out-of-frame recall", "${pct(m.recall)} (${m.recalledEvents}/${m.labelledEvents})", ">= 0.95", "labelled intervals caught"))
        out.println("%-24s %-28s %-12s %s".format("Subject scale", num(m.subjectScale), ">= B0", "median height fraction, compliant takes"))
        for (row in listOf("Setup time", "Instruction latency", "Photo preference", "Usability (SUS)", "Thermal / battery")) {
            out.println("%-24s %-28s %-12s %s".format(row, "n/a", "", "needs app telemetry or raters (Track A)"))
        }
    }

    internal fun labelIntervals(seconds: List<Int>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (s in seconds.sorted()) {
            val last = out.lastOrNull()
            if (last != null && last.second == s * 1000L) out[out.lastIndex] = last.first to (s + 1) * 1000L
            else out += s * 1000L to (s + 1) * 1000L
        }
        return out
    }

    internal fun mergeOverlapping(iv: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (i in iv.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && i.first <= last.second) out[out.lastIndex] = last.first to maxOf(last.second, i.second)
            else out += i
        }
        return out
    }

    private fun overlaps(a: Pair<Long, Long>, b: Pair<Long, Long>) = a.first < b.second && b.first < a.second
}
