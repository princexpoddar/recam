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
