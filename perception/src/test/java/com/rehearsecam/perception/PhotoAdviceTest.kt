package com.rehearsecam.perception

import org.junit.Assert.*
import org.junit.Test

class PhotoAdviceTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private val w = 80
    private val h = 60
    /** A person in the middle third of the frame. */
    private val mask = FloatArray(w*h) { i -> if (i % w in 27..53 && i / w in 10..59) 1f else 0f }

    private fun image(person: Int, background: (Int, Int) -> Int) =
        IntArray(w*h) { i -> val x = i % w; val y = i / w; if (mask[i] > .5f) person else background(x, y) }

    @Test fun plainBalancedBackgroundNeedsNoFix() {
        val pixels = image(rgb(180,140,120)) { _, _ -> rgb(120,150,110) }
        val advice = PhotoAdvisor.advise(PhotoAdvisor.stats(pixels, w, h, mask, w, h))
        assertNull(advice.background)
        assertFalse(advice.suggestBlur)
    }

    @Test fun checkerboardBackgroundIsBusyAndOffersBlur() {
        val pixels = image(rgb(180,140,120)) { x, y -> if ((x/2 + y/2) % 2 == 0) rgb(20,20,20) else rgb(230,230,230) }
        val stats = PhotoAdvisor.stats(pixels, w, h, mask, w, h)
        assertTrue(stats.backgroundClutter!! >= PhotoAdvisor.BUSY)
        val advice = PhotoAdvisor.advise(stats)
        assertTrue(advice.suggestBlur)
        assertTrue(advice.background!!.contains("busy"))
    }

    @Test fun brightWindowBehindPersonIsGlare() {
        val pixels = image(rgb(60,50,45)) { _, _ -> rgb(250,250,250) }
        val advice = PhotoAdvisor.advise(PhotoAdvisor.stats(pixels, w, h, mask, w, h))
        assertTrue(advice.background!!.contains("brighter than you"))
        assertFalse(advice.suggestBlur)
    }

    @Test fun noPersonMeansNoBackgroundAdvice() {
        val pixels = IntArray(w*h) { i -> if ((i % w / 2 + i / w / 2) % 2 == 0) rgb(0,0,0) else rgb(255,255,255) }
        val stats = PhotoAdvisor.stats(pixels, w, h, FloatArray(w*h), w, h)
        assertNull(stats.backgroundClutter)
        assertNull(PhotoAdvisor.advise(stats).background)
    }

    @Test fun lookFollowsLightAndColour() {
        fun lookFor(p: Int) = PhotoAdvisor.advise(PhotoAdvisor.stats(IntArray(w*h) { p }, w, h, null, 0, 0)).look
        assertSame(PhotoLooks.BRIGHT, lookFor(rgb(40,40,40)))
        assertSame(PhotoLooks.WARM, lookFor(rgb(110,130,170)))
        assertSame(PhotoLooks.COOL, lookFor(rgb(220,160,90)))
        assertSame(PhotoLooks.VIVID, lookFor(rgb(140,135,130)))
    }

    @Test fun composedMatricesApplyInOrder() {
        val m = PhotoLooks.then(floatArrayOf(2f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f),
            floatArrayOf(1f,0f,0f,0f,10f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f))
        assertEquals(2f, m[0], 1e-6f)
        assertEquals(10f, m[4], 1e-6f)
        val mono = PhotoLooks.MONO.matrix
        assertEquals(mono[0], mono[5], 1e-6f)
        assertEquals(mono[1], mono[11], 1e-6f)
    }
}

class ReframeTest {
    @Test fun verticalCropOfLandscapeFrameUsesFullHeightAndFollowsThePerson() {
        val (left, top, cw, ch) = Reframe.crop(4000, 3000, Reframe.VERTICAL, SubjectSpot(.8f, .5f, .1f)).toList()
        assertEquals(3000, ch)
        assertEquals(1687, cw)
        assertEquals(0, top)
        assertEquals(4000 - 1687, left) // Clamped at the right edge.
    }

    @Test fun horizontalCropOfPortraitFrameKeepsTheHeadInFrame() {
        val r = Reframe.crop(3000, 4000, Reframe.HORIZONTAL, SubjectSpot(.5f, .6f, .2f))
        assertEquals(3000, r[2])
        assertEquals(1687, r[3])
        assertTrue("head is inside", r[1] <= (.2f * 4000).toInt())
    }

    @Test fun withoutAPersonTheCropIsCentred() {
        val r = Reframe.crop(4000, 3000, Reframe.VERTICAL, null)
        assertEquals((4000 - 1687) / 2, r[0])
    }

    @Test fun subjectNeedsEnoughPersonPixels() {
        assertNull(Reframe.subject(FloatArray(100), 10, 10))
        val mask = FloatArray(100) { i -> if (i % 10 in 6..8 && i / 10 >= 3) 1f else 0f }
        val spot = requireNotNull(Reframe.subject(mask, 10, 10))
        assertEquals(.75f, spot.cx, .01f)
        assertEquals(.3f, spot.top, .01f)
    }
}
