package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.core.quantile
import kotlin.math.hypot

/** Key for the estimated top of the head, which is not a BlazePose landmark. */
const val HEAD_TOP = 33

/**
 * Kinematic extrapolation (report §5.2, Eq. 4). Works in an aspect-corrected image space (x · aspect, y) where
 * one unit is the frame height in both directions, so a metric length maps to the same image length either way.
 */
class Extrapolator(
    private val geom: ImageGeom,
    private val cal: BodyCalibration,
    /** A parent joint must be this close to a frame edge for its child to be extrapolated. */
    private val edgeBand: Float = 0.10f,
    private val visible: Float = 0.5f,
) {
    /** Child ← (parent, grandparent, segment name): the child continues the grandparent→parent direction. */
    private val chains: List<Triple<Int, Pair<Int, Int>, String>> = listOf(
        Triple(15, 13 to 11, "forearm"), Triple(16, 14 to 12, "forearm"),
        Triple(27, 25 to 23, "shin"), Triple(28, 26 to 24, "shin"),
    )

    /** Points that hang off an (observed or extrapolated) end joint: hand points off the wrist, feet off the ankle. */
    private val tips: List<Triple<Int, Pair<Int, Int>, Float>> = listOf(
        // (tip, (end joint, its parent), metres beyond the end joint)
        Triple(19, 15 to 13, 0.10f), Triple(17, 15 to 13, 0.08f), Triple(21, 15 to 13, 0.05f),
        Triple(20, 16 to 14, 0.10f), Triple(18, 16 to 14, 0.08f), Triple(22, 16 to 14, 0.05f),
        Triple(29, 27 to 25, 0.06f), Triple(31, 27 to 25, 0.07f),
        Triple(30, 28 to 26, 0.06f), Triple(32, 28 to 26, 0.07f),
    )

    /**
     * Image scale σ_t in frame heights per metre, from visible segment pairs: the median of image length over
     * metric length. Null when no segment is fully visible.
     */
    fun scale(obs: FrameObs): Double? {
        val img = obs.pose ?: return null
        val ratios = ArrayList<Float>()
        for ((name, pairs) in Segments.PAIRS) {
            val metres = cal.segmentsM[name] ?: continue
            for ((a, b) in pairs) {
                if (img[a].visibility >= visible && img[b].visibility >= visible) ratios += imgLen(img[a], img[b]) / metres
            }
        }
        cal.segmentsM["torso"]?.let { torso ->
            if (listOf(11, 12, 23, 24).all { img[it].visibility >= visible }) {
                ratios += imgLen(mid(img[11], img[12]), mid(img[23], img[24])) / torso
            }
        }
        return if (ratios.isEmpty()) null else quantile(ratios, 0.5).toDouble()
    }

    /** Extrapolated positions of required points that are not visible, plus the head top. */
    fun extrapolate(obs: FrameObs, sigma: Double?): Map<Int, Lm> {
        val img = obs.pose ?: return emptyMap()
        val s = sigma ?: return emptyMap()
        val out = HashMap<Int, Lm>()
        fun seen(i: Int) = img[i].visibility >= visible
        fun pos(i: Int): Lm? = if (seen(i)) img[i] else out[i]

        for ((child, link, segment) in chains) {
            val (parent, grand) = link
            if (seen(child) || !seen(parent) || !seen(grand) || !nearEdge(img[parent])) continue
            val len = cal.segmentsM[segment] ?: continue
            out[child] = extend(img[grand], img[parent], s * len)
        }
        for ((tip, link, metres) in tips) {
            val (end, parent) = link
            if (seen(tip)) continue
            val e = pos(end) ?: continue
            val p = pos(parent) ?: continue
            // Only extend from an end joint that is itself at or beyond the edge band.
            if (end !in out && !nearEdge(e)) continue
            out[tip] = extend(p, e, s * metres)
        }
        // Head top: half the shoulder-midpoint→nose distance again above the nose.
        if (seen(0) && seen(11) && seen(12)) {
            val n = img[0]
            val sm = mid(img[11], img[12])
            out[HEAD_TOP] = Lm(n.x + (n.x - sm.x) * 0.5f, n.y + (n.y - sm.y) * 0.5f, 0f, 1f)
        }
        return out
    }

    /** from + (to − from) direction × length (in frame heights), in aspect-corrected space. */
    private fun extend(from: Lm, to: Lm, length: Double): Lm {
        val dx = (to.x - from.x) * geom.aspect
        val dy = to.y - from.y
        val n = hypot(dx.toDouble(), dy.toDouble())
        if (n < 1e-6) return to.copy(visibility = 0f)
        val ux = dx / n; val uy = dy / n
        return Lm((to.x + ux * length / geom.aspect).toFloat(), (to.y + uy * length).toFloat(), 0f, 0f)
    }

    private fun imgLen(a: Lm, b: Lm): Float = hypot((a.x - b.x) * geom.aspect, a.y - b.y)

    private fun nearEdge(p: Lm) = p.x < edgeBand || p.x > 1 - edgeBand || p.y < edgeBand || p.y > 1 - edgeBand
}

/** One frame's contribution: observed required points and extrapolated ones. */
data class FramePoints(val tNanos: Long, val observed: Map<Int, Lm>, val extrapolated: Map<Int, Lm>, val sigma: Double?) {
    val all: Collection<Lm> get() = observed.values + extrapolated.values
}

/** Envelope options; the B8 ablations switch these off. */
data class EnvelopeOptions(
    val extrapolate: Boolean = true,
    /** Robust bounds (Eq. 5). Use 0.0 / 1.0 for plain max bounds. */
    val qLow: Double = 0.01,
    val qHigh: Double = 0.99,
    /** Body padding beyond the landmarks (fingertips, toe tips), metres. */
    val paddingM: Double = 0.05,
)

/**
 * Accumulates a rehearsal into the envelope Ê (report §5.2, Eq. 5). Robust bounds are taken over the per-frame
 * extremes, so a glitch in a single frame cannot widen the envelope, while a movement repeated in a few frames does.
 */
class EnvelopeAccumulator(
    private val required: Set<Int>,
    private val geom: ImageGeom,
    cal: BodyCalibration,
    private val options: EnvelopeOptions = EnvelopeOptions(),
) {
    private val extrapolator = Extrapolator(geom, cal)
    private val frames = ArrayList<FramePoints>()

    val points: List<FramePoints> get() = frames

    fun add(obs: FrameObs) {
        val img = obs.pose ?: return
        val sigma = extrapolator.scale(obs)
        val observed = required.filter { img[it].visibility >= 0.5f }.associateWith { img[it] }
        val extra = if (options.extrapolate) extrapolator.extrapolate(obs, sigma)
            .filterKeys { it in required || (it == HEAD_TOP && 0 in required) } else emptyMap()
        frames += FramePoints(obs.tNanos, observed, extra, sigma)
    }

    fun addAll(obs: Iterable<FrameObs>) = obs.forEach { add(it) }

    /** Median image scale over the rehearsal (frame heights per metre), or null. */
    fun sigma(): Double? = frames.mapNotNull { it.sigma?.toFloat() }.takeIf { it.isNotEmpty() }?.let { quantile(it, 0.5).toDouble() }

    fun envelope(): NormRect? {
        val usable = frames.filter { it.all.isNotEmpty() }
        if (usable.isEmpty()) return null
        val minX = usable.map { f -> f.all.minOf { it.x } }
        val maxX = usable.map { f -> f.all.maxOf { it.x } }
        val minY = usable.map { f -> f.all.minOf { it.y } }
        val maxY = usable.map { f -> f.all.maxOf { it.y } }
        val padY = ((sigma() ?: 0.0) * options.paddingM).toFloat()
        val padX = padY / geom.aspect
        return NormRect(
            quantile(minX, options.qLow) - padX, quantile(minY, options.qLow) - padY,
            quantile(maxX, options.qHigh) + padX, quantile(maxY, options.qHigh) + padY,
        )
    }
}
