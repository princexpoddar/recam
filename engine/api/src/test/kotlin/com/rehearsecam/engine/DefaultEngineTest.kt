package com.rehearsecam.engine

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.Engine
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The whole Track B engine through the frozen Engine interface, as Track A will call it. */
class DefaultEngineTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames

    private fun engine(lang: Lang = Lang.EN): Engine =
        DefaultEngine().apply { configure(Defaults.shotSpec(Profile.DANCE), Defaults.device, lang) }

    @Test
    fun aDanceSessionEndToEnd() {
        val e = engine()
        // SETUP: live guidance and camera control.
        val setup = frames("clean").map { e.onFrame(it, SessionState.SETUP) }
        assertTrue(setup.all { it.safeRegion.x0 > 0f && it.envelope != null })
        assertTrue(setup.flatMap { it.camera }.any { it is CameraCommand.MeterOn })
        // REHEARSAL: calibrate, plan, verify.
        val cal = e.calibrate(frames("tpose"))
        val plan = e.planFraming(frames("dance_armsweep"), cal)
        assertTrue(plan.utterances.isNotEmpty() && plan.camera.isNotEmpty())
        assertTrue(!e.verify(frames("dance_armsweep")).ok, "the unplanned sweep still leaves the frame")
        // CAPTURE: silent dance take, findings logged.
        val take = frames("hand_out")
        val capture = take.map { e.onFrame(it, SessionState.CAPTURE) }
        assertTrue(capture.all { d -> d.utterances.isEmpty() && d.findings.all { it.severity == Priority.INFO } })
        assertTrue(capture.any { d -> d.findings.any { it.code == "LIMB_OUT" } })
        // REVIEW.
        val report = e.review(take)
        assertEquals(false, report.presetPassed)
        assertTrue(report.recommendation.startsWith("Full retake"))
    }

    @Test
    fun aTravelPhotoSession() {
        val e = DefaultEngine().apply { configure(Defaults.shotSpec(Profile.TRAVEL), Defaults.device, Lang.EN) }
        // The full body touches the bottom margin at 1x: smart zoom widens to 0.8x during setup.
        val setup = frames("clean").map { e.onFrame(it, SessionState.SETUP) }
        assertTrue(setup.flatMap { it.camera }.contains(CameraCommand.SetZoom(0.8f)))
        val top = e.rankBurst(com.rehearsecam.harness.synthetic.Bursts.portrait(gen))
        assertEquals(listOf(2, 5, 3), top.map { it.index })
    }

    @Test
    fun voiceGrammarAndTakeTools() {
        val e = engine()
        assertEquals(com.rehearsecam.contracts.Command.Photos(5), e.parseCommand("पाँच फ़ोटो"))
        assertEquals(null, e.parseCommand("make it cinematic"))
        val reports = listOf("hand_out", "clean").map { e.review(frames(it)) }
        assertEquals(listOf(1, 0), e.rankTakes(reports))
        val keys = e.solveReframe(frames("side_step"), com.rehearsecam.contracts.Aspect.VERTICAL_9_16, 1920, 1080)
        assertEquals(frames("side_step").size, keys.size)
    }

    @Test
    fun renderUsesTheConfiguredLanguage() {
        val f = Finding("READY", Priority.GUIDANCE)
        assertEquals("That's it. Hold right there.", engine().render(f).text)
        assertEquals("बिल्कुल सही, ऐसे ही रहिए।", engine(Lang.HI).render(f).text)
    }

    @Test
    fun setupGuidanceIsSpoken() {
        val e = engine()
        val said = frames("hand_out").flatMap { e.onFrame(it, SessionState.SETUP).utterances }
        assertEquals(listOf("Bring your left hand in a little. It's slipping out on your left."), said.map { it.text })
    }

    @Test
    fun usingTheEngineBeforeConfigureFailsClearly() {
        val e = DefaultEngine()
        val ex = assertFailsWith<IllegalStateException> { e.onFrame(frames("clean").first(), SessionState.SETUP) }
        assertTrue(ex.message!!.contains("configure"))
    }
}
