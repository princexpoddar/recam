package com.rehearsecam.app

import com.rehearsecam.contracts.*
import kotlin.math.*

internal enum class CutStyle(val label: String) { FEET("Footwork"), STUDIO("Studio edit") }

/** Normalized coordinates use the saved video's upright, unmirrored field of view. */
internal object CreativeCuts {
    fun bounds(points: List<Lm>): NormRect? {
        val visible = points.filter { it.visibility >= .55f && it.x.isFinite() && it.y.isFinite() }
        if (visible.size < 2) return null
        return NormRect(visible.minOf { it.x },visible.minOf { it.y },visible.maxOf { it.x },visible.maxOf { it.y })
    }

    fun crop(box: NormRect?, ratio: Float, source: Float, close: Boolean): CropKey {
        val relative = ratio / source
        val maxH = minOf(1f,1f/relative)
        val height = if (box != null && close) maxOf((box.y1-box.y0)*1.45f,
            (box.x1-box.x0)*1.45f/relative, maxH*.48f).coerceAtMost(maxH) else maxH
        val width = (height*relative).coerceAtMost(1f)
        val x = ((box?.let { it.x0+it.x1 } ?: 1f)/2).coerceIn(width/2,1f-width/2)
        val y = ((box?.let { it.y0+it.y1 } ?: 1f)/2).coerceIn(height/2,1f-height/2)
        return CropKey(0,x,y,width,height,0f)
    }

    fun fits(box: NormRect, key: CropKey): Boolean =
        box.x0 >= key.cx-key.w/2 && box.x1 <= key.cx+key.w/2 &&
        box.y0 >= key.cy-key.h/2 && box.y1 <= key.cy+key.h/2

    /** Room kept above the eyes when a crop is too short for the whole body, as a share of the source height. */
    private const val HEADROOM = .085f

    private fun nearest(values: List<Float?>): List<Float>? {
        if (values.all { it == null }) return null
        val out = values.toMutableList()
        for (i in 1..out.lastIndex) if (out[i] == null) out[i] = out[i-1]
        for (i in out.lastIndex-1 downTo 0) if (out[i] == null) out[i] = out[i+1]
        return out.map { requireNotNull(it) }
    }

    /** Stays still inside a dead zone, then eases after the subject so the crop pans instead of jumping. */
    private fun smooth(target: List<Float>, seconds: List<Double>, deadZone: Float): List<Float> {
        var held = target.first()
        val steps = target.map { held = held.coerceIn(it-deadZone, it+deadZone); held }
        var from = 0
        return steps.indices.map { i ->
            while (seconds[i]-seconds[from] > 1.0) from++
            var total = 0.0; var sum = 0.0; var j = from
            while (j < steps.size && seconds[j]-seconds[i] <= 1.0) {
                val d = (seconds[j]-seconds[i])/.4
                val weight = exp(-d*d/2)
                total += weight; sum += weight*steps[j]; j++
            }
            (sum/total).toFloat()
        }
    }

    /**
     * The largest [ratio] crop of the source, following the subject for the whole take. Frames with no detection hold
     * the nearest known position, and a take with nobody in it is cropped around its centre. When the subject is
     * larger than the crop, it keeps the head in view rather than the middle of the body.
     */
    fun follow(frames: List<FrameObs>, offsetNs: Long, ratio: Float, source: Float, tracksObject: Boolean): List<CropKey> {
        val centre = crop(null, ratio, source, false)
        val origin = (frames.firstOrNull()?.tNanos ?: return listOf(centre)) - offsetNs
        val targets = frames.map { frame -> subjectCrop(frame, centre, tracksObject) }
        val xs = nearest(targets.map { it?.cx }) ?: return listOf(centre)
        val ys = nearest(targets.map { it?.cy }) ?: return listOf(centre)
        val seconds = frames.map { (it.tNanos-origin)/1e9 }
        fun inside(value: Float, size: Float) = value.coerceIn(size/2, maxOf(size/2, 1f-size/2))
        val cx = smooth(xs.map { inside(it, centre.w) }, seconds, centre.w*.08f)
        val cy = smooth(ys.map { inside(it, centre.h) }, seconds, centre.h*.08f)
        val keys = frames.indices.map { i ->
            centre.copy(tNanos = frames[i].tNanos-origin, cx = inside(cx[i], centre.w), cy = inside(cy[i], centre.h))
        }
        return if (keys.first().tNanos > 0) listOf(keys.first().copy(tNanos = 0)) + keys else keys
    }

    /** Live previews and saved crops use the same subject, headroom and frame boundaries. */
    fun subjectCrop(frame: FrameObs, centre: CropKey, tracksObject: Boolean): CropKey? {
        val box = subject(frame, tracksObject) ?: return null
        val face = if (tracksObject) null else head(frame)
        val middleX = (box.x0 + box.x1) / 2
        val x = if (box.x1 - box.x0 > centre.w && face != null) (face.x0 + face.x1) / 2 else middleX
        val y = if (box.y1 - box.y0 + HEADROOM > centre.h && !tracksObject)
            (face?.y0 ?: box.y0) - HEADROOM + centre.h / 2 else (box.y0 + box.y1) / 2
        return centre.copy(cx = x.coerceIn(centre.w / 2, 1 - centre.w / 2),
            cy = y.coerceIn(centre.h / 2, 1 - centre.h / 2))
    }

    fun subject(frame: FrameObs, tracksObject: Boolean): NormRect? =
        if (tracksObject) frame.objectBox else frame.pose?.let(::bounds) ?: frame.face?.box

    private fun head(frame: FrameObs): NormRect? = frame.pose?.let { bounds(it.take(11)) } ?: frame.face?.box

    private fun feet(frame: FrameObs): NormRect? {
        val pose = frame.pose ?: return null
        val points = (27..32).mapNotNull(pose::getOrNull)
        if (points.size != 6 || points.any { it.visibility < .55f }) return null
        return bounds(points)
    }

    private fun hands(frame: FrameObs): NormRect? =
        bounds(frame.hands.flatMap { it.landmarks }) ?: frame.pose?.let { pose ->
            bounds((15..22).mapNotNull(pose::getOrNull))
        }

    private fun face(frame: FrameObs) = frame.face?.box ?: frame.pose?.let { bounds(it.take(11)) }

    private fun target(group: List<FrameObs>, style: CutStyle, phase: Int): (FrameObs) -> NormRect? {
        if (style == CutStyle.FEET) return ::feet
        val speaking = group.count { it.audio?.labels?.any { (name, score) ->
            name.contains("speech", true) && score >= .5f
        } == true } * 2 >= group.size
        val handBoxes = group.mapNotNull(::hands)
        val moving = handBoxes.size >= 2 && (handBoxes.maxOf { it.x0 + it.x1 } - handBoxes.minOf { it.x0 + it.x1 } > .14f ||
            handBoxes.maxOf { it.y0 + it.y1 } - handBoxes.minOf { it.y0 + it.y1 } > .14f)
        val choices: List<(FrameObs) -> NormRect?> = when {
            moving -> listOf(::hands, { it.objectBox }, ::face)
            speaking -> listOf(::face, ::hands, { it.objectBox })
            phase % 3 == 2 -> listOf({ it.objectBox }, ::hands, ::face)
            phase % 3 == 0 -> listOf(::face, ::hands, { it.objectBox })
            else -> listOf(::hands, { it.objectBox }, ::face)
        }
        return choices.firstOrNull { pick -> group.count { pick(it) != null } * 2 >= group.size } ?: { null }
    }

    /** Hold one composition per window. Missing detections or long sampling gaps return to the original view. */
    fun plan(frames: List<FrameObs>, offsetNs: Long, source: Float, style: CutStyle): List<CropKey> {
        val origin = (frames.firstOrNull()?.tNanos ?: return emptyList()) - offsetNs
        val wide = crop(null, source, source, false)
        val keys = sortedMapOf(0L to wide)
        var previousFrame: Long? = null
        var previousCutEnd: Long? = null
        fun cut(run: List<Pair<Long, NormRect>>, preceding: Long?) {
            if (run.size < 2) return
            val start = run.first().first - origin
            val end = run.last().first - origin
            if (end - start < 400_000_000L) return
            val box = NormRect(run.minOf { it.second.x0 }, run.minOf { it.second.y0 },
                run.maxOf { it.second.x1 }, run.maxOf { it.second.y1 })
            val view = crop(box, source, source, true)
            if (!fits(box, view) || view.h > .98f) return
            val last = previousCutEnd
            val continuous = last != null && preceding != null && preceding - origin == last && start - last <= 900_000_000L
            if (continuous && last != null) {
                keys.remove(last + 1)
                keys[start - 1] = keys.getValue(last).copy(tNanos = start - 1)
            } else if (start > 0L) keys.putIfAbsent(start - 1, wide.copy(tNanos = start - 1))
            previousCutEnd = end
            keys[start] = view.copy(tNanos = start)
            keys[end] = view.copy(tNanos = end)
            keys[end + 1] = wide.copy(tNanos = end + 1)
        }
        for ((phase, group) in frames.groupBy { ((it.tNanos - origin) / 3_000_000_000L).toInt() }) {
            val pick = target(group, style, phase)
            val run = mutableListOf<Pair<Long, NormRect>>()
            var preceding: Long? = null
            for (frame in group) {
                val box = pick(frame)
                if (box == null || run.lastOrNull()?.let { frame.tNanos - it.first > 900_000_000L } == true) {
                    cut(run, preceding)
                    run.clear()
                }
                if (box != null) {
                    if (run.isEmpty()) preceding = previousFrame
                    run.add(frame.tNanos to box)
                }
                previousFrame = frame.tNanos
            }
            cut(run, preceding)
        }
        return if (keys.size == 1) emptyList() else keys.values.toList()
    }

    private fun quality(frame: FrameObs): Float {
        val visible = frame.pose?.count { it.visibility >= .55f }?.div(33f) ?: 0f
        val subject = maxOf(visible, if (frame.face != null || frame.objectBox != null) .8f else 0f)
        val eyes = minOf(frame.face?.leftEyeOpen ?: 1f, frame.face?.rightEyeOpen ?: 1f)
        return 2f*subject + eyes*.3f + frame.sharpness.coerceIn(0f, 250f)/250f -
            frame.luma.clippedHigh - frame.luma.clippedLow - frame.imu.gyroMag.coerceIn(0f, 1f)
    }

    fun highlight(report: TakeReport, duration: Long, frames: List<FrameObs> = emptyList(), offset: Long = 0): LongRange {
        val length = minOf(duration, 15_000L)
        val last = (duration-length).coerceAtLeast(0)
        val origin = (frames.firstOrNull()?.tNanos ?: 0L) - offset
        val samples = frames.filterIndexed { index, _ -> index % maxOf(1, frames.size/300) == 0 }
        val starts = (0L..last step maxOf(1000L, last/100)) + last +
            report.issues.flatMap { listOf(it.endMs.coerceIn(0,last), (it.startMs-length).coerceIn(0,last)) }
        val best = starts.distinct().minWithOrNull(compareBy<Long> { t ->
            report.issues.sumOf { (minOf(it.endMs,t+length)-maxOf(it.startMs,t)).coerceAtLeast(0) }
        }.thenByDescending { t ->
            val inside = samples.filter { (it.tNanos-origin)/1_000_000 in t until t+length }
            if (inside.isEmpty()) 0.0 else inside.map { quality(it).toDouble() }.average()
        }.thenBy { it }) ?: 0L
        return best until best+length
    }

    fun coverTime(window: LongRange, frames: List<FrameObs>, offset: Long): Long {
        val centre = window.first + (window.last-window.first)/2
        val origin = (frames.firstOrNull()?.tNanos ?: return centre) - offset
        fun ms(frame: FrameObs) = (frame.tNanos-origin)/1_000_000
        return frames.asSequence().filter { ms(it) in window }.maxByOrNull {
            quality(it) - .05f * abs(ms(it)-centre) / maxOf(1L, window.last-window.first)
        }?.let(::ms) ?: centre
    }
}
