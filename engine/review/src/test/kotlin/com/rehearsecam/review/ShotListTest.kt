package com.rehearsecam.review

import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShotListTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames

    @Test
    fun templatesFollowIntroWideDetailOutro() {
        for (t in ShotLists.ALL.values) {
            assertEquals(listOf("intro", "wide", "detail", "outro"), t.steps.map { it.id }, t.name)
            assertTrue(t.steps.all { it.prompt(Lang.EN).isNotBlank() && it.prompt(Lang.HI).isNotBlank() })
        }
        assertEquals(listOf(ShotSize.MEDIUM, ShotSize.WIDE, ShotSize.DETAIL, ShotSize.MEDIUM), ShotLists.REEL.steps.map { it.size })
    }

    @Test
    fun eachStepConfiguresItsOwnShot() {
        val keep = mapOf("landmark" to NormRect(0.7f, 0.2f, 0.95f, 0.9f))
        val wide = ShotLists.VLOG.steps[1].spec(ShotLists.VLOG.landscape, keep)
        assertEquals(Profile.TRAVEL, wide.profile)
        assertEquals(keep, wide.keepClear)
        assertEquals("three_quarter", wide.style)
        assertEquals(5, wide.durationS)
        assertTrue(ShotLists.VLOG.steps[0].spec(true, keep).keepClear.isEmpty(), "keep-clear only applies to the travel shot")
    }

    @Test
    fun bestTakePerShot() {
        val s = ShotListSession(ShotLists.REEL)
        assertEquals(0, s.current)
        val dance = ShotLists.REEL.steps[1].spec(false)
        val reviewer = Reviewer(dance)
        s.addTake(1, reviewer.review(frames("hand_out")))
        s.addTake(1, reviewer.review(frames("clean")))
        s.addTake(1, reviewer.review(frames("subject_lost")))
        assertEquals(1, s.best(1), "the clean take is the best wide shot")
        assertNull(s.best(0))
        assertEquals(0, s.current, "the intro is still to do")
        assertFalse(s.complete)
        val talk = Reviewer(ShotLists.REEL.steps[0].spec(false))
        listOf(0, 2, 3).forEach { s.addTake(it, talk.review(frames("clean"))) }
        assertTrue(s.complete)
        assertEquals(listOf(0, 1, 0, 0), s.edit().map { it.second })
    }
}
