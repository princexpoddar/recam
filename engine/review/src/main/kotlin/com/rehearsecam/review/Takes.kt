package com.rehearsecam.review

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.core.quantile
import kotlin.math.abs
import kotlin.math.hypot

/** In- and out-points of a take, in milliseconds from the start of recording, with why each was chosen. */
data class Trim(val inMs: Long, val outMs: Long, val inReason: String, val outReason: String)

data class TrimThresholds(
    /** Within this fraction of the frame width of the start mark… */
    val nearMark: Float = 0.10f,
    /** …and still (hip-centre speed below this, frame heights per second)… */
    val stillSpeed: Float = 0.06f,
    /** …for this long: the in-point (§5.12). */
    val settleMs: Long = 500,
    /** The subject is approaching the phone once the torso image length exceeds this multiple of its typical length. */
    val approachGrowth: Float = 1.15f,
    /** The approach is dated back to when the torso was last within this multiple of its typical length. */
    val approachStart: Float = 1.03f,
    /** Gone from here to the end of the recording for at least this long: the subject has left. */
    val leftMs: Long = 500,
)

/**
 * Auto-trim (report §5.12): removes the walk-in and the walk-to-phone. The in-point is the first time the subject is
 * within 10 % of the start mark and still for 0.5 s; the out-point is the last time before the subject's image grows
 * rapidly (approaching the phone) or the subject leaves for good. The start mark is where the subject spends the
 * take: the median hip-centre position over the frames with a subject.
 */
class AutoTrim(private val th: TrimThresholds = TrimThresholds()) {
    fun trim(take: List<FrameObs>): Trim {
        if (take.isEmpty()) return Trim(0, 0, "empty", "empty")
        val t0 = take.first().tNanos
        val frameNs = if (take.size > 1) take[1].tNanos - t0 else 66_666_667L
        fun ms(i: Int) = (take[i].tNanos - t0) / 1_000_000L
        val endMs = (take.last().tNanos - t0 + frameNs) / 1_000_000L

        val hips = take.map { f -> f.pose?.takeIf { p -> p[23].visibility >= 0.5f && p[24].visibility >= 0.5f }?.let { (it[23].x + it[24].x) / 2f to (it[23].y + it[24].y) / 2f } }
        val present = hips.mapNotNull { it }
        if (present.isEmpty()) return Trim(0, endMs, "no subject", "no subject")
        val markX = quantile(present.map { it.first }, 0.5)

        // Hip speed over a 3-frame window, robust to landmark jitter.
        val speed = FloatArray(take.size) { i ->
            val h = hips[i]
            val ia = if (i > 0 && hips[i - 1] != null) i - 1 else i
            val ib = if (i < take.lastIndex && hips[i + 1] != null) i + 1 else i
            val a = hips[ia]; val b = hips[ib]
            if (h == null || a == null || b == null || ia == ib) Float.MAX_VALUE
            else hypot(b.first - a.first, b.second - a.second) / ((take[ib].tNanos - take[ia].tNanos) / 1e9f)
        }
        val settleFrames = maxOf(1, (th.settleMs * 1_000_000L / frameNs).toInt())
        fun settled(i: Int) = hips[i]?.let { abs(it.first - markX) <= th.nearMark && speed[i] <= th.stillSpeed } == true

        var inIdx = -1
        var run = 0
        for (i in take.indices) {
            run = if (settled(i)) run + 1 else 0
            if (run >= settleFrames) { inIdx = i - run + 1; break }
        }
        val inMs = if (inIdx <= 0) 0L else ms(inIdx)
        val inReason = if (inIdx <= 0) "start" else "settled at the start mark"
        val from = maxOf(inIdx, 0)

        // Left for good: the subject is absent from some frame to the end, for at least leftMs.
        val lastPresent = hips.indexOfLast { it != null }
        val leftAt = if (lastPresent < take.lastIndex && endMs - ms(lastPresent + 1) >= th.leftMs) lastPresent + 1 else null

        // Approach: torso image length grows past approachGrowth × its typical length.
        val torso = take.map { f ->
            f.pose?.let { p -> hypot((p[11].x + p[12].x - p[23].x - p[24].x) / 2f, (p[11].y + p[12].y - p[23].y - p[24].y) / 2f) }
        }
        val typical = torso.subList(from, take.size).filterNotNull().let { if (it.isEmpty()) null else quantile(it, 0.5) }
        var approachAt: Int? = null
        if (typical != null) {
            val grown = (from until take.size).firstOrNull { i -> torso[i]?.let { it > typical * th.approachGrowth } == true }
            if (grown != null) {
                var j = grown
                while (j > from && torso[j - 1]?.let { it > typical * th.approachStart } == true) j--
                approachAt = j
            }
        }
        val (outIdx, outReason) = listOfNotNull(approachAt?.let { it to "walked to the phone" }, leftAt?.let { it to "left the frame" })
            .minByOrNull { it.first } ?: (null to "end")
        val outMs = outIdx?.let { ms(it) } ?: endMs
        return Trim(inMs, maxOf(outMs, inMs), inReason, outReason)
    }
}

/**
 * Multi-take ranking (report §5.12): by take score (compliance, exposure, audio, steadiness and shutter-style quality
 * over the trimmed take), then fewer critical issues, then the earlier take.
 */
object TakeRanking {
    fun rank(reports: List<TakeReport>): List<Int> = reports.indices.sortedWith(
        compareByDescending<Int> { reports[it].takeScore }
            .thenBy { i -> reports[i].issues.count { it.severity == Priority.CRITICAL } }
            .thenBy { it },
    )
}
