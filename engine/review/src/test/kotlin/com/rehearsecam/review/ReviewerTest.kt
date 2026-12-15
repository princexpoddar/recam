package com.rehearsecam.review

import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewerTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private fun shot(p: Profile, preset: String? = null, landscape: Boolean = true) =
        ShotSpec(p, emptyList(), emptyMap(), landscape = landscape, preset = preset)

    @Test
    fun danceHandOutGivesOneIssueTheRightIntervalAndAFullRetake() {
        val r = Reviewer(shot(Profile.DANCE)).review(frames("hand_out"))
        val issue = r.issues.single()
        assertEquals(FindingCodes.LIMB_OUT, issue.code)
        assertEquals("left_hand", issue.part)
        assertEquals(3000L, issue.startMs, "starts when the hand left, not when the 300 ms rule fired")
        assertEquals(5000L, issue.endMs)
        assertEquals(Priority.CRITICAL, issue.severity, "it fails the preset")
        assertEquals(false, r.presetPassed)
        assertEquals("Full retake recommended: left hand out of frame for 2.0 s at 0:03.", r.recommendation)
        assertEquals(0.75f, r.scores[Checks.FULL_BODY]!!, 0.01f) // 30 of 120 frames out
        assertEquals(1f, r.scores[Checks.FEET])
        assertEquals(0L, r.inMs)
        assertEquals(8000L, r.outMs)
    }

    @Test
    fun cleanTakePassesWithNoIssues() {
        val r = Reviewer(shot(Profile.DANCE)).review(frames("clean"))
        assertTrue(r.issues.isEmpty(), "${r.issues}")
        assertEquals(true, r.presetPassed)
        assertEquals("Looks good. No retake needed.", r.recommendation)
        assertTrue(r.takeScore > 0.95f, "score ${r.takeScore}")
    }

    @Test
    fun subjectLostIsACriticalIssue() {
        val r = Reviewer(shot(Profile.DANCE)).review(frames("subject_lost"))
        val lost = r.issues.single { it.code == FindingCodes.SUBJECT_LOST }
        assertEquals(3000L, lost.startMs)
        assertEquals(4533.0, lost.endMs.toDouble(), 70.0)
        assertEquals(Priority.CRITICAL, lost.severity)
        assertEquals(false, r.presetPassed)
    }

    @Test
    fun repeatedExcursionsBecomeSeparateIssues() {
        val r = Reviewer(shot(Profile.DANCE)).review(frames("dance_armsweep"))
        val hand = r.issues.filter { it.code == FindingCodes.LIMB_OUT && it.part == "right_hand" }
        assertTrue(hand.size >= 2, "one issue per sweep that leaves the frame: $hand")
        assertTrue(hand.zipWithNext().all { (a, b) -> b.startMs > a.endMs }, "intervals do not overlap")
    }

    @Test
    fun portraitDanceFailsTheLandscapeRule() {
        val reviewer = Reviewer(shot(Profile.DANCE, landscape = false))
        val r = reviewer.review(frames("clean"))
        assertEquals(false, r.presetPassed)
        assertTrue(r.recommendation.startsWith("Full retake recommended"), r.recommendation)
        assertTrue(r.recommendation.contains("orientation"), r.recommendation)
    }

    @Test
    fun editableLessonGetsReplacementSegments() {
        val r = Reviewer(shot(Profile.TALK, preset = "lesson", landscape = false)).review(frames("audio_silence"))
        val sil = r.issues.single { it.code == FindingCodes.AUDIO_SILENCE }
        assertEquals(2000.0, sil.startMs.toDouble(), 70.0)
        assertEquals(false, r.presetPassed) // audible only 2 of 8 s
        assertTrue(r.recommendation.startsWith("Re-record 0:02"), r.recommendation)
    }

    @Test
    fun noPresetMeansPresetPassedIsNull() {
        val r = Reviewer(shot(Profile.TRAVEL)).review(frames("clean"))
        assertNull(r.presetPassed)
    }

    @Test
    fun phoneBumpCostsSteadiness() {
        val r = Reviewer(shot(Profile.DANCE)).review(frames("phone_bump"))
        assertEquals(0.5f, r.scores[Checks.STEADY]!!, 0.02f)
        assertTrue(r.issues.any { it.code == FindingCodes.PHONE_MOVED && it.severity == Priority.CRITICAL })
        assertTrue(r.takeScore < Reviewer(shot(Profile.DANCE)).review(frames("clean")).takeScore)
    }

    @Test
    fun hindiRecommendation() {
        val r = Reviewer(shot(Profile.DANCE), Lang.HI).review(frames("hand_out"))
        assertEquals("पूरा दोबारा रिकॉर्ड कीजिए: 0:03 पर 2.0 सेकंड की समस्या।", r.recommendation)
        assertEquals("सब ठीक है। दोबारा रिकॉर्ड करने की ज़रूरत नहीं।", Reviewer(shot(Profile.DANCE), Lang.HI).review(frames("clean")).recommendation)
    }

    @Test
    fun emptyTake() {
        val r = Reviewer(shot(Profile.DANCE)).review(emptyList())
        assertEquals("Nothing was recorded.", r.recommendation)
        assertEquals(false, r.presetPassed)
    }

    @Test
    fun presetsResolveByNameThenProfile() {
        assertEquals("reel", Presets.resolve("REEL", Profile.DANCE)!!.name)
        assertEquals("dance_competition", Presets.resolve(null, Profile.DANCE)!!.name)
        assertEquals("sign_video", Presets.resolve(null, Profile.SIGN)!!.name)
        assertNull(Presets.resolve(null, Profile.PRODUCT))
        assertEquals("dance_competition", Presets.resolve("unknown", Profile.DANCE)!!.name)
    }
}
