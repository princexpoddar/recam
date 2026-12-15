package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.core.quantile
import kotlin.math.abs

/**
 * Subject lock for two-person mode (report F22): keeps each person's identity across frames, whatever order the pose
 * model lists them in. Each track predicts its hip centre at constant velocity; a frame's detections go to the
 * assignment with the smaller total distance to the predictions, so two dancers crossing keep their labels.
 * Track 0 starts as the person on the image left.
 */
class SubjectLock(
    /** A track unseen for this long forgets its velocity. */
    private val staleMs: Long = 1000,
) {
    private class Track(var x: Float, var y: Float, var vx: Float = 0f, var vy: Float = 0f, var t: Long)
    private var tracks: Array<Track?> = arrayOfNulls(2)

    /** Returns the detections reordered as [person 0, person 1]; a person not detected in this frame is null. */
    fun assign(poses: List<List<Lm>>, tNanos: Long): List<List<Lm>?> {
        val dets = poses.take(2)
        val hips = dets.map { hip(it) }
        val out = arrayOfNulls<List<Lm>>(2)
        if (tracks.all { it == null }) {
            dets.indices.sortedBy { hips[it].first }.forEachIndexed { k, i -> out[k] = dets[i] }
        } else {
            val pred = tracks.map { tr -> tr?.let { predict(it, tNanos) } }
            fun cost(i: Int, k: Int): Float = pred[k]?.let { p -> abs(hips[i].first - p.first) + abs(hips[i].second - p.second) } ?: 0.5f
            when (dets.size) {
                1 -> out[if (cost(0, 0) <= cost(0, 1)) 0 else 1] = dets[0]
                2 -> if (cost(0, 0) + cost(1, 1) <= cost(0, 1) + cost(1, 0)) { out[0] = dets[0]; out[1] = dets[1] } else { out[0] = dets[1]; out[1] = dets[0] }
            }
        }
        for (k in 0..1) out[k]?.let { update(k, hip(it), tNanos) }
        return out.toList()
    }

    private fun predict(tr: Track, t: Long): Pair<Float, Float> {
        val dt = (t - tr.t) / 1e9f
        if (dt * 1000 > staleMs) return tr.x to tr.y
        return tr.x + tr.vx * dt to tr.y + tr.vy * dt
    }

    private fun update(k: Int, h: Pair<Float, Float>, t: Long) {
        val tr = tracks[k]
        if (tr == null) { tracks[k] = Track(h.first, h.second, t = t); return }
        val dt = (t - tr.t) / 1e9f
        if (dt > 0f && dt * 1000 <= staleMs) {
            tr.vx = 0.6f * tr.vx + 0.4f * (h.first - tr.x) / dt
            tr.vy = 0.6f * tr.vy + 0.4f * (h.second - tr.y) / dt
        } else { tr.vx = 0f; tr.vy = 0f }
        tr.x = h.first; tr.y = h.second; tr.t = t
    }

    private fun hip(p: List<Lm>) = (p[23].x + p[24].x) / 2f to (p[23].y + p[24].y) / 2f

    /**
     * Splits a two-person stream into one FrameObs stream per person. [poses] are each frame's image poses and
     * [worlds] the matching world poses, in the same order (when the tracker provides them; distance estimation
     * needs them). A person missing from a frame gets no pose there.
     */
    fun split(frames: List<FrameObs>, poses: List<List<List<Lm>>>, worlds: List<List<List<Lm>>>? = null): Pair<List<FrameObs>, List<FrameObs>> {
        require(frames.size == poses.size && (worlds == null || worlds.size == poses.size))
        val a = ArrayList<FrameObs>(frames.size); val b = ArrayList<FrameObs>(frames.size)
        for ((i, f) in frames.withIndex()) {
            val p = poses[i]
            val (pa, pb) = assign(p, f.tNanos)
            fun world(x: List<Lm>?) = x?.let { worlds?.get(i)?.getOrNull(p.indexOf(it)) }
            a += f.copy(pose = pa, poseWorld = world(pa)); b += f.copy(pose = pb, poseWorld = world(pb))
        }
        return a to b
    }
}

/**
 * Union envelope for duets (F22): the robust bounds of Eq. 5 taken over each frame's extremes across *both* people,
 * so the framing keeps everyone in view while one person's rare excursion still cannot widen it.
 */
object UnionEnvelope {
    fun of(people: List<EnvelopeAccumulator>, geom: ImageGeom, options: EnvelopeOptions = EnvelopeOptions()): NormRect? {
        val byTime = people.flatMap { it.points }.filter { it.all.isNotEmpty() }.groupBy { it.tNanos }
        if (byTime.isEmpty()) return null
        val frames = byTime.values.map { fs -> fs.flatMap { it.all } }
        val sigma = people.mapNotNull { it.sigma() }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val padY = (sigma * options.paddingM).toFloat()
        val padX = padY / geom.aspect
        return NormRect(
            quantile(frames.map { f -> f.minOf { it.x } }, options.qLow) - padX,
            quantile(frames.map { f -> f.minOf { it.y } }, options.qLow) - padY,
            quantile(frames.map { f -> f.maxOf { it.x } }, options.qHigh) + padX,
            quantile(frames.map { f -> f.maxOf { it.y } }, options.qHigh) + padY,
        )
    }
}

/** Plans framing for two people from their rehearsal streams (as split by [SubjectLock]). */
fun RehearsalPlanner.planUnion(
    personA: List<FrameObs>, personB: List<FrameObs>,
    calA: BodyCalibration? = null, calB: BodyCalibration? = null,
) = planFromAccumulators(
    listOf(
        EnvelopeAccumulator(profile.required, geom, calA ?: calibration ?: Segments.defaults(), envelopeOptions).apply { addAll(personA) },
        EnvelopeAccumulator(profile.required, geom, calB ?: calibration ?: Segments.defaults(), envelopeOptions).apply { addAll(personB) },
    ),
    personA.ifEmpty { personB },
)
