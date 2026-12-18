package com.rehearsecam.app

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

/** A photo with nobody in it should not be coached about limbs, stepping or pose. */
class SceneShotTest {
    private val device = DeviceProfile(1f, 3f, 4f, 5f, 640, .3f, -3, 3, emptySet(), false)

    /** An engine that always reports a limb out of frame and a tilted phone, and asks to zoom. */
    private class Nagging(base: FakeEngine = FakeEngine()) : Engine by base {
        override fun onFrame(obs: FrameObs, state: SessionState) = FrameDecision(
            listOf(Finding("LIMB_OUT", Priority.GUIDANCE), Finding("TILT", Priority.GUIDANCE)),
            listOf(Utterance("Hand out", Priority.GUIDANCE, "LIMB_OUT"), Utterance("Tilted", Priority.GUIDANCE, "TILT")),
            listOf(CameraCommand.SetZoom(1.4f)), false, null, NormRect(.1f, .1f, .9f, .9f))
    }

    private fun frame(i: Int, person: Boolean) = FrameObs(i * 100_000_000L, 1f, false, null, null, emptyList(),
        if (person) FaceObs(NormRect(.4f, .2f, .6f, .4f)) else null,
        LumaStats(.5f, null, .5f, null, null, 0f, 0f), ChromaStats(null, null), 10f, ImuObs(0f, 0f, 0f, false), null)

    private fun session(medium: Medium) = SessionController(Nagging()).apply {
        openCamera(); configure(device); changeSpec(spec.copy(medium = medium))
    }

    @Test fun anEmptyPhotoDropsPersonCoachingButKeepsCameraAdvice() {
        val session = session(Medium.PHOTO)
        (0..15).forEach { session.observe(frame(it, person = false)) }
        assertTrue(session.sceneOnly)
        val decision = requireNotNull(session.decision)
        assertEquals(listOf("TILT"), decision.findings.map { it.code })
        assertEquals(listOf("TILT"), decision.utterances.map { it.findingCode })
        assertTrue("no auto zoom on a scene", decision.camera.isEmpty())
    }

    @Test fun aPersonStepsInAndCoachingReturns() {
        val session = session(Medium.PHOTO)
        (0..15).forEach { session.observe(frame(it, person = false)) }
        session.observe(frame(16, person = true))
        assertFalse(session.sceneOnly)
        assertTrue(session.decision!!.findings.any { it.code == "LIMB_OUT" })
    }

    @Test fun briefLossOfThePersonIsNotAScene() {
        val session = session(Medium.PHOTO)
        session.observe(frame(0, person = true))
        (1..5).forEach { session.observe(frame(it, person = false)) }
        assertFalse(session.sceneOnly)
    }

    @Test fun videoKeepsPersonCoaching() {
        val session = session(Medium.VIDEO)
        (0..15).forEach { session.observe(frame(it, person = false)) }
        assertFalse(session.sceneOnly)
        assertTrue(session.decision!!.findings.any { it.code == "LIMB_OUT" })
    }
}
