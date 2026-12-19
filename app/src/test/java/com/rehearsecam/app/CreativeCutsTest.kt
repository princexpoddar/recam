package com.rehearsecam.app

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class CreativeCutsTest {
    private fun frame(ms: Long, feet: Boolean = false, box: NormRect? = null): FrameObs {
        val pose = if (!feet) null else List(33) { i -> Lm(.42f + (i%2)*.1f, .75f+i*.003f) }
        return FrameObs(ms*1_000_000, 1f, false, pose, null, emptyList(), null,
            LumaStats(.5f,null,.5f,null,null,0f,0f), ChromaStats(null,null), 0f,
            ImuObs(0f,0f,0f,false), null, objectBox = box)
    }

    @Test fun fullBodyInPortraitCannotFitWideCrop() {
        val box = NormRect(.35f,.05f,.65f,.95f)
        val wide = CreativeCuts.crop(box, 16f/9, 9f/16, false)
        assertFalse(CreativeCuts.fits(box, wide))
        assertTrue(CreativeCuts.fits(box, CreativeCuts.crop(box, 9f/16, 9f/16, false)))
    }

    @Test fun footworkUsesFileTimeAndHoldsWideDuringUntrackedWindows() {
        val frames = (0..14).map { frame(100_000L + it*500, feet = it in 6..11) }
        val keys = CreativeCuts.plan(frames, 500_000_000L, 16f/9, CutStyle.FEET)
        assertEquals(0L, keys.first().tNanos)
        assertEquals(1f, keys.first().w)
        assertEquals(3_500_000_000L, keys.first { it.w < 1f }.tNanos)
        assertEquals(1f, keys.last().w)
        assertTrue(keys.zipWithNext().all { (a,b) -> a.tNanos < b.tNanos })
    }

    @Test fun missingFeetNeverInventACloseUpAndMarkedDetailIsUsableWithoutAPerson() {
        val frames = (0..6).map { frame(it*500L, box = NormRect(.6f,.5f,.8f,.65f)) }
        assertTrue(CreativeCuts.plan(frames, 0, 1.2f, CutStyle.FEET).isEmpty())
        val first = CreativeCuts.plan(frames, 0, 1.2f, CutStyle.STUDIO).first()
        assertTrue(first.w < 1f && first.cx > .6f)
    }

    @Test fun highlightSkipsTheBadIntroAndUsesTheEntireShortClip() {
        val report = TakeReport(emptyMap(),listOf(Issue(0, 8000, "TILT", null, Priority.GUIDANCE)), null, "", 0, 25000, .8f)
        assertEquals(8000L until 23000L, CreativeCuts.highlight(report, 23000))
        assertEquals(0L until 1000L, CreativeCuts.highlight(report, 1000))
    }

    @Test fun landscapeReferenceFitsInMiddleOfPortraitCanvas() {
        val result = fitReference(NormRect(0f,0f,1f,1f), 16f/9, 9f/16)
        assertEquals(0f,result.x0,0f)
        assertEquals(1f,result.x1,0f)
        assertEquals(.5f,(result.y0+result.y1)/2,.001f)
        assertEquals(81f/256f,result.y1-result.y0,.001f)
    }

    private fun person(ms: Long, x: Float, top: Float = .1f, bottom: Float = .95f) = frame(ms).copy(pose = List(33) { i ->
        when { i < 11 -> Lm(x+(i%3-1)*.01f, top+.01f*(i%2)); i >= 27 -> Lm(x, bottom); else -> Lm(x+(i%2*2-1)*.05f, (top+bottom)/2) }
    })

    @Test fun fullBodyInPortraitStillGetsARealWideCropWithTheHeadInView() {
        val keys = CreativeCuts.follow((0..20).map { person(it*200L, .5f) }, 0, 16f/9, 9f/16, false)
        assertTrue(keys.all { it.w == 1f && it.h < .33f })
        assertTrue(keys.all { it.cy-it.h/2 < .1f && it.cy+it.h/2 > .3f })
    }

    @Test fun missedDetectionsHoldTheCropInsteadOfDroppingIt() {
        val frames = (0..40).map { if (it in 10..15 || it == 0) frame(it*100L) else person(it*100L, .7f) }
        val keys = CreativeCuts.follow(frames, 0, 9f/16, 16f/9, false)
        assertTrue(keys.all { kotlin.math.abs(it.cx-.7f) < .03f && it.w < .33f })
    }

    @Test fun verticalCropFollowsAWalkSmoothlyAndStaysInsideTheSource() {
        val frames = (0..100).map { person(it*100L, .05f+.9f*it/100) }
        val keys = CreativeCuts.follow(frames, 250_000_000L, 9f/16, 16f/9, false)
        assertEquals(0L, keys.first().tNanos)
        assertTrue(keys.all { it.cx-it.w/2 >= -1e-5f && it.cx+it.w/2 <= 1.00001f })
        assertTrue(keys.zipWithNext().all { (a, b) -> b.cx >= a.cx-1e-5f && b.cx-a.cx < .02f })
        assertTrue(keys.last().cx - keys.first().cx > .5f)
    }

    @Test fun emptySceneIsCroppedAroundItsCentre() {
        val keys = CreativeCuts.follow((0..5).map { frame(it*100L) }, 0, 16f/9, 9f/16, false)
        assertTrue(keys.all { it.cx == .5f && it.cy == .5f && it.w == 1f })
        assertEquals(1, CreativeCuts.follow(emptyList(), 0, 16f/9, 9f/16, false).size)
    }
}
