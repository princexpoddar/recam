package com.rehearsecam.reframe

import com.rehearsecam.contracts.Aspect
import com.rehearsecam.contracts.CropKey
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.core.boundingBox
import com.rehearsecam.core.quantile
import com.rehearsecam.framing.ProfileSpec
import kotlin.math.abs

/**
 * One axis of Eq. 13 (report §5.13): find c minimising
 *   Σ ρ(c_t − g_t) + α Σ (c_t − c_{t−1})² + β Σ (c_{t+1} − 2c_t + c_{t−1})²
 * with ρ a dead-zone loss, ρ(e) = (max(0, |e| − dz))², so the virtual camera holds still while the subject stays in the
 * central band of the crop, subject to lo_t ≤ c_t ≤ hi_t (crop inside the source, envelope inside the crop).
 *
 * Solved by an active-set iteration: frames inside their dead zone contribute no data term, frames outside are pulled
 * to the nearest edge of it, and violated bounds become heavy data terms pulling to the bound. Each step is one
 * pentadiagonal SPD solve in O(n); the loop stops when the active set no longer changes (a few steps in practice).
 */
class PathSolver(
    val alpha: Double = 20.0,
    val beta: Double = 400.0,
    val maxIterations: Int = 30,
    /** Weight that turns a violated bound into an (almost) hard constraint. */
    private val boundWeight: Double = 1e4,
    /** Keeps the system positive definite when every frame is inside the dead zone. */
    private val epsilon: Double = 1e-6,
) {
    /** Iterations the last [solve] used. */
    var lastIterations = 0
        private set

    /**
     * [lo]/[hi]: per-frame bounds (envelope inside the crop), enforced with [softWeight] so the path may give a little
     * where smoothness demands it; [hardLo]/[hardHi]: bounds that always hold (crop inside the source).
     */
    fun solve(
        g: DoubleArray, dz: Double, lo: DoubleArray, hi: DoubleArray,
        hardLo: Double = Double.NEGATIVE_INFINITY, hardHi: Double = Double.POSITIVE_INFINITY,
        softWeight: Double = boundWeight,
    ): DoubleArray {
        val n = g.size
        require(lo.size == n && hi.size == n)
        if (n == 0) return DoubleArray(0)
        val sLo = DoubleArray(n) { minOf(lo[it], hi[it]) }
        val sHi = DoubleArray(n) { maxOf(lo[it], hi[it]) }
        if (n == 1) return doubleArrayOf(g[0].coerceIn(sLo[0], sHi[0]).coerceIn(hardLo, hardHi))
        var c = solvePenta(DoubleArray(n) { 1.0 }, g)
        val w = DoubleArray(n)
        val y = DoubleArray(n)
        val state = IntArray(n) { Int.MIN_VALUE }
        lastIterations = 0
        for (iter in 0 until maxIterations) {
            var changed = false
            for (t in 0 until n) {
                val e = c[t] - g[t]
                val s = when {
                    c[t] < hardLo - 1e-9 -> 4
                    c[t] > hardHi + 1e-9 -> 5
                    c[t] < sLo[t] - 1e-9 -> 2
                    c[t] > sHi[t] + 1e-9 -> 3
                    e > dz -> 1
                    e < -dz -> -1
                    else -> 0
                }
                // A frame held at a bound stays held while its own target would still cross it.
                val keep = when (state[t]) {
                    4 -> g[t] - dz < hardLo
                    5 -> g[t] + dz > hardHi
                    2 -> g[t] - dz < sLo[t] && s != 4 && s != 5
                    3 -> g[t] + dz > sHi[t] && s != 4 && s != 5
                    else -> false
                }
                val ns = if (keep) state[t] else s
                if (ns != state[t]) { changed = true; state[t] = ns }
                when (ns) {
                    4 -> { y[t] = hardLo; w[t] = boundWeight }
                    5 -> { y[t] = hardHi; w[t] = boundWeight }
                    2 -> { y[t] = sLo[t].coerceIn(hardLo, hardHi); w[t] = softWeight }
                    3 -> { y[t] = sHi[t].coerceIn(hardLo, hardHi); w[t] = softWeight }
                    1 -> { y[t] = g[t] + dz; w[t] = 1.0 }
                    -1 -> { y[t] = g[t] - dz; w[t] = 1.0 }
                    else -> { y[t] = c[t]; w[t] = 0.0 }
                }
                w[t] += epsilon
            }
            lastIterations = iter + 1
            if (!changed && iter > 0) break
            c = solvePenta(w, y)
        }
        for (t in 0 until n) c[t] = c[t].coerceIn(hardLo, hardHi)
        return c
    }

    /** Solves (W + α DᵀD + β D₂ᵀD₂) c = W y by banded Cholesky (bandwidth 2). */
    internal fun solvePenta(w: DoubleArray, y: DoubleArray): DoubleArray {
        val n = w.size
        // Diagonals of the symmetric matrix: d0 (main), d1 (first off), d2 (second off).
        val d0 = DoubleArray(n) { w[it] }
        val d1 = DoubleArray(n)
        val d2 = DoubleArray(n)
        for (t in 1 until n) { // α (c_t − c_{t−1})²
            d0[t - 1] += alpha; d0[t] += alpha; d1[t - 1] -= alpha
        }
        for (t in 1 until n - 1) { // β (c_{t+1} − 2c_t + c_{t−1})², coefficients (1, −2, 1) on t−1, t, t+1
            d0[t - 1] += beta; d0[t] += 4 * beta; d0[t + 1] += beta
            d1[t - 1] -= 2 * beta; d1[t] -= 2 * beta
            d2[t - 1] += beta
        }
        // L Lᵀ with L lower-banded: l0 (diag), l1 (sub), l2 (sub-sub).
        val l0 = DoubleArray(n); val l1 = DoubleArray(n); val l2 = DoubleArray(n)
        for (i in 0 until n) {
            if (i >= 2) l2[i] = d2[i - 2] / l0[i - 2]
            if (i >= 1) l1[i] = (d1[i - 1] - (if (i >= 2) l2[i] * l1[i - 1] else 0.0)) / l0[i - 1]
            val s = d0[i] - l1[i] * l1[i] - l2[i] * l2[i]
            l0[i] = kotlin.math.sqrt(maxOf(s, 1e-300))
        }
        val b = DoubleArray(n) { w[it] * y[it] }
        val z = DoubleArray(n)
        for (i in 0 until n) z[i] = (b[i] - (if (i >= 1) l1[i] * z[i - 1] else 0.0) - (if (i >= 2) l2[i] * z[i - 2] else 0.0)) / l0[i]
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) x[i] = (z[i] - (if (i + 1 < n) l1[i + 1] * x[i + 1] else 0.0) - (if (i + 2 < n) l2[i + 2] * x[i + 2] else 0.0)) / l0[i]
        return x
    }
}

data class ReframeOptions(
    /** Dead zone: the subject may move within the central 20 % of the crop without the crop moving. */
    val deadZoneFraction: Double = 0.10,
    /** Space kept around the subject envelope when sizing the crop. */
    val padding: Float = 0.04f,
    /** At most this digital crop (zoom) relative to the largest crop that fits. */
    val maxCrop: Float = 2.0f,
    /** The crop is sized for this quantile of the envelope size, so brief extremes do not shrink the subject. */
    val sizeQuantile: Double = 0.98,
    /** Weight of the envelope-inside-crop bound against the path's smoothness (the source bound is hard). */
    val envelopeWeight: Double = 100.0,
)

/**
 * Virtual camera operator (report §5.13): one fixed-size crop of the requested aspect whose centre follows the
 * subject along the non-causally smoothed path of Eq. 13, with horizon correction from the IMU roll (F19).
 * Coordinates are normalised to the source frame; landmarks are assumed to share the recording's field of view.
 */
class Reframer(
    private val spec: ProfileSpec,
    private val solver: PathSolver = PathSolver(),
    private val options: ReframeOptions = ReframeOptions(),
) {
    fun solve(take: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey> {
        if (take.isEmpty()) return emptyList()
        val outAspect = if (aspect == Aspect.LANDSCAPE_16_9) 16.0 / 9.0 else 9.0 / 16.0
        val srcAspect = srcW.toDouble() / srcH
        // Crop size as fractions of the source: w·srcW / (h·srcH) = outAspect.
        val hMax = minOf(1.0, srcAspect / outAspect)
        val widthPerHeight = outAspect / srcAspect

        val env = take.map { envelope(it) }
        val known = env.filterNotNull()
        val p = options.padding
        val needH = if (known.isEmpty()) hMax else quantile(known.map { it.y1 - it.y0 + 2 * p }, options.sizeQuantile).toDouble()
        val needW = if (known.isEmpty()) 0.0 else quantile(known.map { it.x1 - it.x0 + 2 * p }, options.sizeQuantile).toDouble()
        val h = maxOf(needH, needW / widthPerHeight).coerceIn(hMax / options.maxCrop, hMax)
        val w = h * widthPerHeight

        val filled = fillGaps(env)
        val n = take.size
        fun axis(centre: (NormRect) -> Float, lo: (NormRect) -> Float, hi: (NormRect) -> Float, size: Double): DoubleArray {
            val g = DoubleArray(n) { filled[it]?.let(centre)?.toDouble() ?: 0.5 }
            // The crop stays inside the source (hard); the envelope stays inside the crop (soft, with half the sizing
            // padding as slack so landmark jitter does not move a crop that only just fits).
            val minC = size / 2
            val maxC = 1 - size / 2
            val q = p / 2
            val loB = DoubleArray(n) { t -> ((filled[t]?.let(hi)?.toDouble() ?: 0.5) + q - size / 2).coerceIn(minC, maxC) }
            val hiB = DoubleArray(n) { t -> ((filled[t]?.let(lo)?.toDouble() ?: 0.5) - q + size / 2).coerceIn(minC, maxC) }
            return solver.solve(g, options.deadZoneFraction * size, loB, hiB, minC, maxC, options.envelopeWeight)
        }
        val cx = axis({ (it.x0 + it.x1) / 2 }, { it.x0 }, { it.x1 }, w)
        val cy = axis({ (it.y0 + it.y1) / 2 }, { it.y0 }, { it.y1 }, h)

        // Horizon: counter-rotate by the phone roll, smoothed without a dead zone.
        val roll = DoubleArray(n) { -take[it].imu.rollDeg.toDouble() }
        val rollPath = if (n < 2) roll else PathSolver(alpha = solver.alpha, beta = solver.beta).solvePenta(DoubleArray(n) { 1.0 }, roll)

        return take.indices.map { t -> CropKey(take[t].tNanos, cx[t].toFloat(), cy[t].toFloat(), w.toFloat(), h.toFloat(), rollPath[t].toFloat()) }
    }

    /** Required-part envelope of a frame (visible points only), or null with no subject. */
    private fun envelope(f: FrameObs): NormRect? {
        if (spec.tracksObject) return f.objectBox
        val pose = f.pose ?: return null
        val pts = spec.required.map { pose[it] }.filter { it.visibility >= 0.5f }
        return if (pts.size < 3) null else boundingBox(pts)
    }

    /** Frames without a subject hold the nearest known envelope (previous, else next). */
    private fun fillGaps(env: List<NormRect?>): List<NormRect?> {
        val out = env.toMutableList()
        var last: NormRect? = null
        for (i in out.indices) { if (out[i] == null) out[i] = last else last = out[i] }
        var next: NormRect? = null
        for (i in out.indices.reversed()) { if (env[i] == null && out[i] == null) out[i] = next else if (env[i] != null) next = env[i] }
        return out
    }

    companion object {
        /** Largest second difference of a path (smoothness measure for tests and plots). */
        fun maxJerk(c: DoubleArray): Double = (1 until c.size - 1).maxOfOrNull { abs(c[it + 1] - 2 * c[it] + c[it - 1]) } ?: 0.0
    }
}
