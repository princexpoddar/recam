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
}
