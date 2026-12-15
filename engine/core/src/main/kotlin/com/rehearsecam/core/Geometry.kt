package com.rehearsecam.core

import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

// Geometry on normalised image coordinates: x to the right, y down, both in [0, 1] inside the frame.

val NormRect.width: Float get() = x1 - x0
val NormRect.height: Float get() = y1 - y0
val NormRect.cx: Float get() = (x0 + x1) / 2f
val NormRect.cy: Float get() = (y0 + y1) / 2f
val NormRect.area: Float get() = if (width <= 0f || height <= 0f) 0f else width * height

fun NormRect.contains(x: Float, y: Float): Boolean = x in x0..x1 && y in y0..y1
fun NormRect.contains(p: Lm): Boolean = contains(p.x, p.y)
fun NormRect.contains(r: NormRect): Boolean = r.x0 >= x0 && r.x1 <= x1 && r.y0 >= y0 && r.y1 <= y1

fun NormRect.union(o: NormRect) = NormRect(minOf(x0, o.x0), minOf(y0, o.y0), maxOf(x1, o.x1), maxOf(y1, o.y1))

/** Overlap rectangle, or null when the rectangles do not overlap. */
fun NormRect.intersect(o: NormRect): NormRect? {
    val r = NormRect(maxOf(x0, o.x0), maxOf(y0, o.y0), minOf(x1, o.x1), minOf(y1, o.y1))
    return if (r.x1 > r.x0 && r.y1 > r.y0) r else null
}

/** Fraction of this rectangle's area covered by [o] (0 when disjoint or degenerate). */
fun NormRect.overlapFraction(o: NormRect): Float {
    val a = area
    if (a == 0f) return 0f
    return (intersect(o)?.area ?: 0f) / a
}

/** Grows the rectangle by dx on the left and right and dy on the top and bottom (negative values shrink it). */
fun NormRect.expand(dx: Float, dy: Float) = NormRect(x0 - dx, y0 - dy, x1 + dx, y1 + dy)

fun NormRect.translate(dx: Float, dy: Float) = NormRect(x0 + dx, y0 + dy, x1 + dx, y1 + dy)

/** Clamps every edge into the frame [0, 1]². */
fun NormRect.clampToFrame() = NormRect(x0.coerceIn(0f, 1f), y0.coerceIn(0f, 1f), x1.coerceIn(0f, 1f), y1.coerceIn(0f, 1f))

/** Bounding box of [points], or null for an empty list. */
fun boundingBox(points: Iterable<Lm>): NormRect? {
    var x0 = Float.POSITIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY
    var x1 = Float.NEGATIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY
    var any = false
    for (p in points) {
        any = true
        if (p.x < x0) x0 = p.x; if (p.x > x1) x1 = p.x
        if (p.y < y0) y0 = p.y; if (p.y > y1) y1 = p.y
    }
    return if (any) NormRect(x0, y0, x1, y1) else null
}

/** Safe-region margins as fractions of the frame (report §3, Table 4). */
data class Margins(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    init {
        require(left >= 0f && right >= 0f && top >= 0f && bottom >= 0f) { "margins must be non-negative" }
        require(left + right < 1f && top + bottom < 1f) { "margins leave no safe region" }
    }

    /** S_π = [m_l, 1 − m_r] × [m_t, 1 − m_b] (Eq. 1). */
    fun safeRegion() = NormRect(left, top, 1f - right, 1f - bottom)

    fun scaled(k: Float) = Margins(left * k, right * k, top * k, bottom * k)

    companion object {
        fun uniform(m: Float) = Margins(m, m, m, m)
        fun sidesTopBottom(sides: Float, topBottom: Float) = Margins(sides, sides, topBottom, topBottom)
    }
}

/**
 * Where a point lands after changing zoom by factor [k] = newZoom / oldZoom, about the optical centre:
 * p ↦ (p − ½)·k + ½ (report §5.4). k > 1 zooms in (points move outward), k < 1 zooms out.
 */
fun zoomCoord(v: Float, k: Float): Float = (v - 0.5f) * k + 0.5f

fun zoomPoint(p: Lm, k: Float): Lm = p.copy(x = zoomCoord(p.x, k), y = zoomCoord(p.y, k))

fun zoomRect(r: NormRect, k: Float) = NormRect(zoomCoord(r.x0, k), zoomCoord(r.y0, k), zoomCoord(r.x1, k), zoomCoord(r.y1, k))

/**
 * Euclidean distance between two image points in units of frame *height*, so that distances are not
 * stretched by a non-square frame. [aspect] is width / height (4/3 for 640×480).
 */
fun imageDistance(a: Lm, b: Lm, aspect: Float): Float = hypot((a.x - b.x) * aspect, a.y - b.y)

/**
 * Linear-interpolated quantile, q in [0, 1] (q = 0.01 → 1st percentile). Used for robust envelope bounds (Eq. 5).
 * Throws on an empty list.
 */
fun quantile(values: List<Float>, q: Double): Float {
    require(values.isNotEmpty()) { "quantile of an empty list" }
    require(q in 0.0..1.0) { "q must be in [0, 1]" }
    val s = values.sorted()
    val pos = q * (s.size - 1)
    val lo = floor(pos).toInt()
    val hi = ceil(pos).toInt()
    if (lo == hi) return s[lo]
    val f = (pos - lo).toFloat()
    return s[lo] + (s[hi] - s[lo]) * f
}
