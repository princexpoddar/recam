package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.framing.FindingCodes.AUDIO_CLIPPING
import com.rehearsecam.framing.FindingCodes.AUDIO_SILENCE
import com.rehearsecam.framing.FindingCodes.KEEP_CLEAR_BLOCKED
import com.rehearsecam.framing.FindingCodes.LIGHT_DRIFT
import com.rehearsecam.framing.FindingCodes.LIMB_OUT
import com.rehearsecam.framing.FindingCodes.ONSET
import com.rehearsecam.framing.FindingCodes.PHONE_MOVED
import com.rehearsecam.framing.FindingCodes.SUBJECT_LOST
import com.rehearsecam.framing.FindingCodes.TILT
import com.rehearsecam.framing.FindingCodes.WIND
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Each Table 7 detector fires on its own synthetic fixture and stays quiet on the clean take (TASKS.md B3). */
class DetectorsTest {
    private data class Frame(val t: Double, val findings: List<Finding>) {
        fun of(code: String) = findings.filter { it.code == code }
    }

    private val gen = SyntheticGenerator()

    private fun run(name: String, state: SessionState, profile: Profile? = null): List<Frame> {
        val s = checkNotNull(Scenarios.byName(name)) { name }
        val framing = Framing(ShotSpec(profile ?: s.profile, emptyList(), s.keepClear, landscape = true))
        return gen.generate(s).frames.map { Frame(it.tNanos / 1e9, framing.update(it, state).findings) }
    }

    private fun List<Frame>.with(code: String) = filter { it.of(code).isNotEmpty() }
    private fun List<Frame>.onsets(code: String) = flatMap { f -> f.of(code).filter { it.params[ONSET] == "true" }.map { f.t to it } }
    private val frame = 1 / 15.0

    @Test fun cameraLevelToleranceAndSpeechRearm() {
        val base = gen.generate(checkNotNull(Scenarios.byName("clean"))).frames.first()
        for (mode in com.rehearsecam.contracts.LevelMode.entries) {
            val tolerance = mode.toleranceDegrees.toFloat()
            val spec = ShotSpec(Profile.TALK,emptyList(),emptyMap(),false,levelMode=mode)
            val framing = Framing(spec)
            var tick = 0L
            fun sample(degrees: Float, count: Int): List<Framing.Result> = List(count) {
                framing.update(base.copy(tNanos=tick++*100_000_000L,imu=base.imu.copy(rollDeg=degrees)),SessionState.PREFLIGHT)
            }
            assertTrue(sample(tolerance,15).all { r -> r.findings.none { it.code == TILT } })
            val tilted = sample(tolerance+2,180)
            assertEquals(1,tilted.flatMap { it.utterances }.count { it.findingCode == TILT })
            sample(0f,15)
            assertEquals(1,sample(-tolerance-2,15).flatMap { it.utterances }.count { it.findingCode == TILT })
        }
    }

    @Test
    fun cleanTakeIsQuietForEveryProfileAndState() {
        for (p in Profile.entries) for (state in SessionState.entries) {
            val noisy = run("clean", state, p).filter { it.findings.isNotEmpty() }
            assertTrue(noisy.isEmpty(), "$p/$state: ${noisy.firstOrNull()}")
        }
    }

    @Test
    fun handOutIsLoggedAfter300msAndAlertedAfterOneSecond() {
        val frames = run("hand_out", SessionState.SETUP)
        val active = frames.with(LIMB_OUT)
        // Out from 3.0 s to 5.0 s: logged from 3.3 s, until the hand comes back.
        assertEquals(3.3, active.first().t, frame + 1e-9)
        assertTrue(active.last().t < 5.0)
        val f = active.first().of(LIMB_OUT).single()
        assertEquals(mapOf("part" to "left_hand", "side" to "left"), f.params.filterKeys { it == "part" || it == "side" })
        // The subject's left hand left by the image right edge, which is the user's left.
        val onsets = frames.onsets(LIMB_OUT)
        assertEquals(listOf(Priority.INFO, Priority.GUIDANCE), onsets.map { it.second.severity })
        assertEquals(4.0, onsets[1].first, frame + 1e-9)
        assertTrue(frames.all { fr -> fr.of(LIMB_OUT).all { it.params["part"] == "left_hand" } }, "only the left hand")
    }

    @Test
    fun danceTakeStaysSilentButStillLogs() {
        val frames = run("hand_out", SessionState.CAPTURE)
        assertTrue(frames.with(LIMB_OUT).isNotEmpty())
        assertTrue(frames.all { fr -> fr.findings.all { it.severity == Priority.INFO } })
        // The same take under an earcon profile alerts.
        val talk = run("hand_out", SessionState.CAPTURE, Profile.TRAVEL)
        assertTrue(talk.any { fr -> fr.of(LIMB_OUT).any { it.severity == Priority.GUIDANCE } })
    }

    @Test
    fun armSweepLosesTheRightHandOnTheUsersRight() {
        val out = run("dance_armsweep", SessionState.SETUP).flatMap { it.of(LIMB_OUT) }
        assertTrue(out.isNotEmpty())
        assertTrue(out.all { it.params["part"] == "right_hand" && it.params["side"] == "right" }, "${out.map { it.params }.distinct()}")
    }

    @Test
    fun jumpLosesTheHandsThroughTheTop() {
        val out = run("jump", SessionState.SETUP).flatMap { it.of(LIMB_OUT) }
        assertTrue(out.isNotEmpty())
        assertTrue(out.any { it.params["side"] == "top" })
        assertTrue(out.map { it.params["part"] }.toSet().containsAll(setOf("left_hand", "right_hand")))
    }

    @Test
    fun sideStepTakesTheLeftHandOutOnTheUsersLeft() {
        val out = run("side_step", SessionState.SETUP).flatMap { it.of(LIMB_OUT) }
        assertTrue(out.any { it.params["part"] == "left_hand" && it.params["side"] == "left" })
    }

    @Test
    fun subjectLostAlertsAfterOneSecondWithoutLimbNoise() {
        val frames = run("subject_lost", SessionState.SETUP)
        val onsets = frames.onsets(SUBJECT_LOST)
        assertEquals(listOf(Priority.INFO, Priority.CRITICAL), onsets.map { it.second.severity })
        assertEquals(4.0, onsets[1].first, frame + 1e-9)
        assertTrue(frames.with(LIMB_OUT).isEmpty(), "no limb findings while nobody is there")
        assertTrue(frames.with(SUBJECT_LOST).last().t < 4.5)
    }

    @Test
    fun phoneBumpIsFlaggedOnceAndStaysFlagged() {
        val frames = run("phone_bump", SessionState.ARMED)
        val moved = frames.with(PHONE_MOVED)
        assertEquals(4.0, moved.first().t, 1e-9)
        assertEquals(frames.last().t, moved.last().t)
        assertEquals(frames.count { it.t >= 4.0 - 1e-9 }, moved.size, "every frame from the bump on")
        assertEquals(1, frames.onsets(PHONE_MOVED).size)
        assertEquals(Priority.CRITICAL, moved.first().of(PHONE_MOVED).single().severity)
        assertEquals("true", moved.first().of(PHONE_MOVED).single().params["shock"])
        // Not watched before the phone is armed.
        assertTrue(run("phone_bump", SessionState.SETUP).with(PHONE_MOVED).isEmpty())
    }

    @Test
    fun tiltAfterTheBumpIsReportedDuringSetup() {
        val tilt = run("phone_bump", SessionState.SETUP).with(TILT)
        assertEquals(4.5, tilt.first().t, frame + 1e-9)
        assertEquals("3", tilt.first().of(TILT).single().params["deg"])
        assertTrue(run("phone_bump", SessionState.CAPTURE).with(TILT).isEmpty(), "tilt is a setup check")
    }

    @Test
    fun darkFaceDriftsAfterTwoSeconds() {
        val frames = run("dark_scene", SessionState.CAPTURE)
        val drift = frames.with(LIGHT_DRIFT)
        assertEquals(2.0, drift.first().t, frame + 1e-9)
        val f = drift.first().of(LIGHT_DRIFT).single()
        assertEquals("dark", f.params["direction"])
        assertEquals(Priority.GUIDANCE, f.severity)
        assertTrue(run("backlit", SessionState.CAPTURE).with(LIGHT_DRIFT).isNotEmpty(), "an underexposed face is drift too")
    }

    @Test
    fun silentMicrophoneIsFlaggedAfterThreeSecondsWhenSpeechIsExpected() {
        val sil = run("audio_silence", SessionState.CAPTURE).with(AUDIO_SILENCE)
        assertEquals(5.0, sil.first().t, frame + 1e-9)
        assertTrue(run("audio_silence", SessionState.CAPTURE, Profile.DANCE).with(AUDIO_SILENCE).isEmpty(), "dance expects no speech")
        assertTrue(run("audio_silence", SessionState.SETUP).with(AUDIO_SILENCE).isEmpty(), "audio is only analysed while recording")
    }

    @Test
    fun clippingIsFlaggedWhileItLasts() {
        val clip = run("audio_clipping", SessionState.CAPTURE).with(AUDIO_CLIPPING)
        assertEquals(3.3, clip.first().t, frame + 1e-9)
        assertTrue(clip.last().t < 5.0)
    }

    @Test
    fun windIsFlaggedAfterTwoSeconds() {
        val w = run("wind", SessionState.CAPTURE).with(WIND)
        assertEquals(4.0, w.first().t, frame + 1e-9)
        assertEquals(Priority.GUIDANCE, w.first().of(WIND).single().severity)
    }

    @Test
    fun walkingIntoTheKeepClearRegionIsFlagged() {
        val frames = run("travel_keep_clear", SessionState.SETUP)
        val blocked = frames.with(KEEP_CLEAR_BLOCKED)
        assertTrue(blocked.isNotEmpty())
        assertTrue(blocked.first().t > 2.0, "only once the subject is in the region for 1 s")
        assertEquals("landmark", blocked.first().of(KEEP_CLEAR_BLOCKED).single().params["label"])
        assertTrue(frames.filter { it.t < 1.5 }.none { it.of(KEEP_CLEAR_BLOCKED).isNotEmpty() })
    }
}
