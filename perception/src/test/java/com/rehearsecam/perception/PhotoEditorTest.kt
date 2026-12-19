package com.rehearsecam.perception

import org.junit.Assert.*
import org.junit.Test

class PhotoEditorTest {
    private val w = 64
    private val h = 64
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ramp(from: Int, to: Int, red: Float = 1f, blue: Float = 1f) = IntArray(w*h) { i ->
        val v = from + (to-from)*(i % w)/(w-1)
        rgb((v*red).toInt().coerceAtMost(255), v, (v*blue).toInt().coerceAtMost(255))
    }
    private fun mean(p: IntArray, shift: Int = 8) = p.map { (it shr shift) and 255 }.average()
    private fun suggest(p: IntArray, keep: Boolean = false) = PhotoEditor.suggest(p, w, h, null, 0, 0, keep)

    @Test fun neutralEditChangesNothing() {
        val image = ramp(0, 255, .9f, .7f)
        assertArrayEquals(image, PhotoEditor.render(image, w, h, PhotoEdit()))
    }

    @Test fun everySliderMovesThePhotoAndKeepsTonesInOrder() {
        val image = ramp(20, 230, 1f, .6f)
        for (item in Adjustment.entries) for (value in listOf(item.min, 1f)) {
            if (value == 0f) continue
            val edit = PhotoEdit().with(item, value)
            assertFalse("$item $value", image.contentEquals(PhotoEditor.render(image, w, h, edit)))
            assertTrue("$item $value", PhotoEditor.curve(edit, 1f).toList().zipWithNext().all { (a, b) -> b >= a-1e-3f })
        }
        val both = PhotoEdit().with(Adjustment.SHADOWS, 1f).with(Adjustment.HIGHLIGHTS, -1f)
        assertTrue(PhotoEditor.curve(both, 1f).toList().zipWithNext().all { (a, b) -> b >= a-1e-3f })
    }

    @Test fun darkPhotoIsBrightenedAndBrightPhotoIsCalmed() {
        val dark = ramp(5, 110)
        assertTrue(suggest(dark)[Adjustment.BRIGHTNESS] > 0 || suggest(dark)[Adjustment.WHITES] > 0)
        assertTrue(mean(PhotoEditor.render(dark, w, h, suggest(dark))) > mean(dark)+25)
        val bright = ramp(150, 255)
        assertTrue(mean(PhotoEditor.render(bright, w, h, suggest(bright))) < mean(bright)-10)
    }

    @Test fun castIsReducedButProductColoursAreLeftAlone() {
        val blue = ramp(60, 200, .88f, 1.08f)
        val fixed = PhotoEditor.render(blue, w, h, suggest(blue))
        assertTrue(mean(fixed, 0)-mean(fixed, 16) < mean(blue, 0)-mean(blue, 16))
        val product = suggest(blue, keep = true)
        assertEquals(0f, product[Adjustment.WARMTH], 0f)
        assertEquals(0f, product[Adjustment.SATURATION], 0f)
    }

    @Test fun flatFrameHasNothingToFix() {
        assertTrue(suggest(IntArray(w*h) { rgb(120, 120, 120) }).isNeutral)
        assertTrue(PhotoEditor.describe(PhotoEdit()).startsWith("Light and colour already look good"))
    }

    @Test fun personDecidesTheExposureAgainstABrightWindow() {
        val mask = FloatArray(w*h) { if (it % w in 24..40) 1f else 0f }
        val image = IntArray(w*h) { if (mask[it] > .5f) rgb(50+it % 20, 45+it % 20, 40+it % 20) else rgb(240, 240, 240) }
        assertTrue(PhotoEditor.suggest(image, w, h, mask, w, h)[Adjustment.BRIGHTNESS] > .2f)
    }
}
