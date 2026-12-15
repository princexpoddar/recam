package com.rehearsecam.core

import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeometryTest {
    private val eps = 1e-5f

    @Test
    fun rectBasics() {
        val r = NormRect(0.2f, 0.1f, 0.6f, 0.5f)
        assertEquals(0.4f, r.width, eps); assertEquals(0.4f, r.height, eps)
        assertEquals(0.4f, r.cx, eps); assertEquals(0.3f, r.cy, eps)
        assertEquals(0.16f, r.area, eps)
        assertTrue(r.contains(0.2f, 0.5f))
        assertFalse(r.contains(0.61f, 0.3f))
        assertTrue(r.contains(NormRect(0.3f, 0.2f, 0.5f, 0.4f)))
        assertEquals(0f, NormRect(0.5f, 0.5f, 0.4f, 0.6f).area)
    }

    @Test
    fun unionIntersectAndOverlap() {
        val a = NormRect(0f, 0f, 0.5f, 0.5f)
        val b = NormRect(0.25f, 0.25f, 0.75f, 0.75f)
        assertEquals(NormRect(0f, 0f, 0.75f, 0.75f), a.union(b))
        assertEquals(NormRect(0.25f, 0.25f, 0.5f, 0.5f), a.intersect(b))
        assertEquals(0.25f, a.overlapFraction(b), eps)
        assertNull(a.intersect(NormRect(0.6f, 0.6f, 0.9f, 0.9f)))
        assertEquals(0f, a.overlapFraction(NormRect(0.6f, 0.6f, 0.9f, 0.9f)))
    }

    @Test
    fun expandTranslateClamp() {
        val r = NormRect(0.1f, 0.1f, 0.9f, 0.9f)
        assertEquals(NormRect(0f, 0.15f, 1f, 0.85f), r.expand(0.1f, -0.05f).roundTo())
        assertEquals(NormRect(0.3f, 0f, 1.1f, 0.8f), r.translate(0.2f, -0.1f).roundTo())
        assertEquals(NormRect(0f, 0f, 1f, 0.5f), NormRect(-0.2f, -0.1f, 1.3f, 0.5f).clampToFrame())
    }

    @Test
    fun boundingBoxOfLandmarks() {
        val box = boundingBox(listOf(Lm(0.3f, 0.6f), Lm(-0.1f, 0.2f), Lm(0.5f, 0.9f)))
        assertEquals(NormRect(-0.1f, 0.2f, 0.5f, 0.9f), box)
        assertNull(boundingBox(emptyList()))
    }

    @Test
    fun marginsGiveTheSafeRegionOfEquationOne() {
        // Dance profile, Table 4: 8 % sides, 6 % top and bottom.
        val dance = Margins.sidesTopBottom(0.08f, 0.06f).safeRegion()
        assertEquals(NormRect(0.08f, 0.06f, 0.92f, 0.94f), dance.roundTo())
        assertEquals(NormRect(0.15f, 0.15f, 0.85f, 0.85f), Margins.uniform(0.15f).safeRegion().roundTo())
        assertEquals(Margins(0.16f, 0.16f, 0.12f, 0.12f), Margins.sidesTopBottom(0.08f, 0.06f).scaled(2f))
        assertFailsWith<IllegalArgumentException> { Margins(0.5f, 0.5f, 0f, 0f) }
        assertFailsWith<IllegalArgumentException> { Margins(-0.1f, 0f, 0f, 0f) }
    }

    @Test
    fun zoomTransformKeepsTheCentreAndScalesAboutIt() {
        assertEquals(0.5f, zoomCoord(0.5f, 3f), eps)
        assertEquals(1.0f, zoomCoord(0.75f, 2f), eps)      // zoom in 2×: a quarter off-centre hits the edge
        assertEquals(0.25f, zoomCoord(0f, 0.5f), eps)      // zoom out 2×: the old edge moves inward
        val p = zoomPoint(Lm(0.9f, 0.1f, 0.3f, 0.8f), 0.5f)
        assertEquals(0.7f, p.x, eps); assertEquals(0.3f, p.y, eps)
        assertEquals(0.3f, p.z); assertEquals(0.8f, p.visibility)
        assertEquals(NormRect(0.25f, 0.25f, 0.75f, 0.75f), zoomRect(NormRect(0f, 0f, 1f, 1f), 0.5f))
        // Zooming by k then 1/k is the identity.
        assertEquals(0.123f, zoomCoord(zoomCoord(0.123f, 1.7f), 1 / 1.7f), eps)
    }

    @Test
    fun imageDistanceCorrectsForAspect() {
        // 0.3 of width on a 4:3 frame = 0.4 of height.
        assertEquals(0.4f, imageDistance(Lm(0.2f, 0.5f), Lm(0.5f, 0.5f), 4f / 3f), eps)
        // (0.3 width, 0.3 height) → (0.4, 0.3) in height units → 0.5.
        assertEquals(0.5f, imageDistance(Lm(0f, 0f), Lm(0.3f, 0.3f), 4f / 3f), eps)
    }

    @Test
    fun quantileInterpolatesLinearly() {
        val v = (0..100).map { it / 100f }.shuffled(java.util.Random(1))
        assertEquals(0.01f, quantile(v, 0.01), eps)
        assertEquals(0.99f, quantile(v, 0.99), eps)
        assertEquals(0.5f, quantile(v, 0.5), eps)
        assertEquals(2.5f, quantile(listOf(1f, 2f, 3f, 4f), 0.5), eps)
        assertEquals(7f, quantile(listOf(7f), 0.99))
        assertFailsWith<IllegalArgumentException> { quantile(emptyList(), 0.5) }
        assertFailsWith<IllegalArgumentException> { quantile(listOf(1f), 1.5) }
    }

    private fun NormRect.roundTo(): NormRect {
        fun r(v: Float) = Math.round(v * 1000f) / 1000f
        return NormRect(r(x0), r(y0), r(x1), r(y1))
    }
}
