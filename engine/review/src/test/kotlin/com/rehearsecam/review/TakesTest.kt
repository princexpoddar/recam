package com.rehearsecam.review

import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.contracts.Issue
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TakesTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private val dance = ShotSpec(Profile.DANCE, emptyList(), emptyMap(), landscape = true)

    @Test
    fun walkInAndWalkToPhoneAreTrimmed() {
        val t = AutoTrim().trim(frames("walk_in_out"))
        // Walks in 0–1.5 s and is still at the mark from 1.5 s; walks to the phone from 7.0 s.
        assertEquals(1500.0, t.inMs.toDouble(), 140.0, "in ${t.inMs} (${t.inReason})")
        assertEquals("settled at the start mark", t.inReason)
        assertEquals(7000.0, t.outMs.toDouble(), 270.0, "out ${t.outMs} (${t.outReason})")
        assertEquals("walked to the phone", t.outReason)
    }

    @Test
    fun aStillTakeIsNotTrimmed() {
        val t = AutoTrim().trim(frames("clean"))
        assertEquals(0L, t.inMs)
        assertEquals(6000L, t.outMs)
        assertEquals("end", t.outReason)
    }

    @Test
    fun leavingForGoodEndsTheTakeButAShortAbsenceDoesNot() {
        val lost = AutoTrim().trim(frames("subject_lost"))
        assertEquals("end", lost.outReason, "subject returns at 4.5 s")
        val cut = frames("clean").take(60) // 4 s
        val gone = cut + frames("subject_lost").drop(45).take(20).map { it.copy(tNanos = it.tNanos + 1_000_000_000L) }
        val t = AutoTrim().trim(gone)
        assertEquals("left the frame", t.outReason)
        assertEquals(4000.0, t.outMs.toDouble(), 70.0)
    }

    @Test
    fun theReviewCoversOnlyTheTrimmedTake() {
        val r = Reviewer(dance).review(frames("walk_in_out"))
        assertEquals(1500.0, r.inMs.toDouble(), 140.0)
        assertEquals(7000.0, r.outMs.toDouble(), 270.0)
        // The walk-in (subject entering from off-frame) is not an issue of the performance.
        assertTrue(r.issues.none { it.code == FindingCodes.SUBJECT_LOST }, "${r.issues}")
        assertTrue(r.issues.all { it.startMs >= r.inMs - 500 }, "issue times are on the recording clock")
        val untrimmed = Reviewer(dance, autoTrim = false).review(frames("walk_in_out"))
        assertTrue(untrimmed.issues.isNotEmpty())
        assertTrue(r.takeScore > untrimmed.takeScore)
    }

    @Test
    fun takesAreRankedByScoreThenCriticalIssuesThenOrder() {
        val reviewer = Reviewer(dance)
        val reports = listOf("hand_out", "clean", "phone_bump", "subject_lost").map { reviewer.review(frames(it)) }
        val order = TakeRanking.rank(reports)
        assertEquals(1, order.first(), "the clean take wins: ${reports.map { it.takeScore }}")
        assertTrue(order.indexOf(0) < order.indexOf(3), "a hand out for 2 s beats leaving the frame")

        fun rep(score: Float, critical: Int) = TakeReport(emptyMap(), List(critical) { Issue(0, 1, "X", null, Priority.CRITICAL) }, null, "", 0, 1, score)
        assertEquals(listOf(1, 0, 2), TakeRanking.rank(listOf(rep(0.8f, 2), rep(0.8f, 0), rep(0.8f, 2))))
    }

    @Test
    fun qualityCountsSharpFramesWithEyesOpen() {
        val r = Reviewer(dance).review(frames("clean").map { it.copy(sharpness = if (it.tNanos < 3_000_000_000L) 20f else 150f) })
        assertEquals(0.5f, r.scores[Checks.QUALITY]!!, 0.02f)
    }
}
