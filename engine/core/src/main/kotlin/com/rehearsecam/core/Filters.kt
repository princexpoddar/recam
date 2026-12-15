package com.rehearsecam.core

import com.rehearsecam.contracts.Lm
import kotlin.math.PI
import kotlin.math.abs

/**
 * 1€ filter (Casiez, Roussel & Vogel, CHI 2012; report §5.1, ref [16]): an adaptive low-pass filter that
 * removes jitter at low speed and adds little lag at high speed.
 *
 * @param minCutoff cutoff frequency (Hz) at rest; lower = smoother, more lag.
 * @param beta speed coefficient; higher = less lag on fast motion.
 * @param dCutoff cutoff (Hz) for the derivative estimate.
 */
class OneEuroFilter(
    private val minCutoff: Double = 1.0,
    private val beta: Double = 2.0,
    private val dCutoff: Double = 1.0,
) {
    private var lastT = Double.NaN
    private var x = 0.0
    private var dx = 0.0

    val initialized: Boolean get() = !lastT.isNaN()

    fun reset() { lastT = Double.NaN }

    /** Filters [value] observed at time [tSeconds]. A non-increasing timestamp returns the last output unchanged. */
    fun filter(value: Double, tSeconds: Double): Double {
        if (lastT.isNaN()) {
            lastT = tSeconds; x = value; dx = 0.0
            return value
        }
        val dt = tSeconds - lastT
        if (dt <= 0.0) return x
        lastT = tSeconds
        val rawDx = (value - x) / dt
        dx += alpha(dCutoff, dt) * (rawDx - dx)
        val cutoff = minCutoff + beta * abs(dx)
        x += alpha(cutoff, dt) * (value - x)
        return x
    }

    private fun alpha(cutoff: Double, dt: Double): Double {
        val tau = 1.0 / (2 * PI * cutoff)
        return 1.0 / (1.0 + tau / dt)
    }
}

/**
 * Smooths a whole landmark set (pose: 33, hand: 21) with one 1€ filter per coordinate.
 * Filters reset after a gap longer than [maxGapSeconds] (or when the set disappears), so a point
 * that reappears elsewhere does not glide there.
 */
class LandmarkSmoother(
    private val size: Int,
    private val minCutoff: Double = 1.0,
    private val beta: Double = 2.0,
    private val maxGapSeconds: Double = 0.5,
) {
    private val fx = Array(size) { OneEuroFilter(minCutoff, beta) }
    private val fy = Array(size) { OneEuroFilter(minCutoff, beta) }
    private var lastT = Double.NaN

    /** Returns smoothed landmarks (visibility passed through), or null when [lms] is null. */
    fun smooth(lms: List<Lm>?, tSeconds: Double): List<Lm>? {
        if (lms == null) { reset(); return null }
        require(lms.size == size) { "expected $size landmarks, got ${lms.size}" }
        if (!lastT.isNaN() && tSeconds - lastT > maxGapSeconds) reset()
        lastT = tSeconds
        return lms.mapIndexed { i, p ->
            p.copy(
                x = fx[i].filter(p.x.toDouble(), tSeconds).toFloat(),
                y = fy[i].filter(p.y.toDouble(), tSeconds).toFloat(),
            )
        }
    }

    fun reset() {
        fx.forEach { it.reset() }
        fy.forEach { it.reset() }
        lastT = Double.NaN
    }
}

/**
 * Per-landmark visibility with hysteresis (report §5.1): a point goes *out* once its visibility has been
 * below [outBelow] for [outFrames] consecutive frames, and comes back *in* as soon as it is above [inAbove].
 * Values between the thresholds keep the current state. Every point starts out.
 */
class VisibilityHysteresis(
    private val size: Int,
    private val outBelow: Float = 0.4f,
    private val inAbove: Float = 0.6f,
    private val outFrames: Int = 3,
) {
    init {
        require(outBelow <= inAbove) { "outBelow must not exceed inAbove" }
        require(outFrames >= 1)
    }

    private val inside = BooleanArray(size)
    private val lowRun = IntArray(size)

    fun isIn(i: Int): Boolean = inside[i]

    /** Snapshot of all states. */
    fun states(): BooleanArray = inside.copyOf()

    /** Updates from one frame's landmarks; null (nobody detected) counts as zero visibility for every point. */
    fun update(lms: List<Lm>?): BooleanArray {
        if (lms != null) require(lms.size == size) { "expected $size landmarks, got ${lms.size}" }
        for (i in 0 until size) step(i, lms?.get(i)?.visibility ?: 0f)
        return states()
    }

    private fun step(i: Int, v: Float) {
        when {
            v > inAbove -> { inside[i] = true; lowRun[i] = 0 }
            v < outBelow -> {
                lowRun[i]++
                if (lowRun[i] >= outFrames) inside[i] = false
            }
            else -> lowRun[i] = 0
        }
    }

    fun reset() {
        inside.fill(false)
        lowRun.fill(0)
    }
}

/**
 * True once a condition has held continuously for [minNanos] (for detector rules such as
 * "out of frame ≥ 300 ms" or "subject lost ≥ 1 s", report Table 7). Any false sample restarts the clock.
 */
class Persistence(private val minNanos: Long) {
    private var since: Long? = null

    /** Feeds one sample; returns whether the condition has now persisted long enough. */
    fun update(condition: Boolean, tNanos: Long): Boolean {
        if (!condition) { since = null; return false }
        val start = since ?: tNanos.also { since = it }
        return tNanos - start >= minNanos
    }

    /** How long the condition has held, or 0 when it is false. */
    fun heldNanos(tNanos: Long): Long = since?.let { tNanos - it } ?: 0L

    fun reset() { since = null }

    companion object {
        fun ms(ms: Long) = Persistence(ms * 1_000_000L)
    }
}
