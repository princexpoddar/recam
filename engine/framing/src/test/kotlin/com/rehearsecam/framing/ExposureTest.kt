package com.rehearsecam.framing

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExposureTest {
    private val device = Defaults.device // 1/6 EV steps, −12..12
    private val frameNs = 66_666_667L

    /** Simple camera: face luminance doubles per +1 EV of compensation, clipped to [0, 1]. */
    private fun plant(y0: Float, steps: Int) = (y0 * 2.0.pow(steps * device.evStepSize.toDouble())).toFloat().coerceIn(0f, 1f)

    private class Run(val y: List<Float>, val steps: List<Int>, val changeTimes: List<Long>)

    private fun closedLoop(y0: Float, seconds: Int = 10): Run {
        val c = ExposureController(device)
        val ys = ArrayList<Float>(); val st = ArrayList<Int>(); val changes = ArrayList<Long>()
        for (i in 0 until seconds * 15) {
            val t = i * frameNs
            val y = plant(y0, c.steps)
            ys += y
            c.update(y, t)?.let { changes += t }
            st += c.steps
        }
        return Run(ys, st, changes)
    }

    private fun signChanges(steps: List<Int>): Int {
        val deltas = steps.zipWithNext { a, b -> b - a }.filter { it != 0 }
        return deltas.zipWithNext().count { (a, b) -> (a > 0) != (b > 0) }
    }

    @Test
    fun darkFaceConvergesIntoTheBandWithoutOscillating() {
        val r = closedLoop(0.25f)
        assertTrue(r.y.last() in 0.45f..0.55f, "final ${r.y.last()}")
        assertEquals(0, signChanges(r.steps), "monotonic")
        assertTrue(r.steps.zipWithNext().all { (a, b) -> b - a in 0..1 }, "one step at a time")
        assertTrue(r.changeTimes.zipWithNext().all { (a, b) -> b - a >= 300_000_000L }, "at most one change per 300 ms")
        // Converges within ~5 s (6 steps of 1/6 EV ≈ one stop).
        val firstIn = r.y.indexOfFirst { it in 0.45f..0.55f }
        assertTrue(firstIn in 0 until 75, "in band after ${firstIn / 15.0} s")
        // Once in the band, it holds.
        assertTrue(r.y.drop(firstIn).all { it in 0.45f..0.55f })
    }

    @Test
    fun brightFaceComesDown() {
        val r = closedLoop(0.85f)
        assertTrue(r.y.last() in 0.45f..0.55f, "final ${r.y.last()}")
        assertTrue(r.steps.last() < 0)
        assertEquals(0, signChanges(r.steps))
    }

    @Test
    fun aFaceInTheBandIsLeftAlone() {
        val r = closedLoop(0.5f)
        assertTrue(r.changeTimes.isEmpty())
    }

    @Test
    fun compensationIsClampedToTheDeviceRange() {
        val r = closedLoop(0.01f, seconds = 20)
        assertEquals(device.evMax, r.steps.last())
        assertTrue(r.steps.all { it <= device.evMax })
    }

    @Test
    fun noFaceNoChange() {
        assertEquals(null, ExposureController(device).update(null, 0))
    }

    @Test
    fun backlitFixtureConvergesInClosedLoopThroughFraming() {
        // Feed the fixture through Framing, applying each exposure command to the face luminance.
        val sc = Scenarios.byName("backlit")!!
        val framing = Framing(ShotSpec(Profile.TALK, emptyList(), emptyMap(), landscape = false), device = device)
        var steps = 0
        val history = ArrayList<Int>()
        var lastY = 0f
        for (f in SyntheticGenerator().generate(sc).frames) {
            val y0 = f.luma.face!!
            lastY = plant(y0, steps)
            val adjusted: FrameObs = f.copy(luma = f.luma.copy(face = lastY))
            for (c in framing.update(adjusted, SessionState.SETUP).camera) if (c is CameraCommand.SetExposureSteps) steps = c.steps
            history += steps
        }
        assertTrue(lastY in 0.45f..0.55f, "final face luma $lastY after ${history.last()} steps")
        assertEquals(0, signChanges(history))
    }

    @Test
    fun meteringFollowsTheFaceOnlyWhenItMovesFar() {
        fun meters(name: String) = Framing(Scenarios.byName(name)!!.let { ShotSpec(it.profile, emptyList(), emptyMap(), true) })
            .let { fr -> SyntheticGenerator().generate(Scenarios.byName(name)!!).frames.flatMap { fr.update(it, SessionState.SETUP).camera }.filterIsInstance<CameraCommand.MeterOn>() }
        assertEquals(1, meters("clean").size, "metered once on a still subject")
        val moving = meters("side_step")
        assertTrue(moving.size in 3..10, "re-metered as the subject walks: ${moving.size}")
    }

    @Test
    fun noCameraCommandsOutsideControlStates() {
        val framing = Framing(ShotSpec(Profile.TALK, emptyList(), emptyMap(), false), device = device)
        val cmds = SyntheticGenerator().generate(Scenarios.byName("backlit")!!).frames.flatMap { framing.update(it, SessionState.REVIEW).camera }
        assertTrue(cmds.isEmpty())
    }

    // ---------------------------------------------------------------- lighting advisor

    private fun advice(name: String, state: SessionState = SessionState.SETUP): List<Pair<Double, com.rehearsecam.contracts.Finding>> {
        val adv = LightingAdvisor()
        return SyntheticGenerator().generate(Scenarios.byName(name)!!).frames.flatMap { f -> adv.evaluate(f, state).map { f.tNanos / 1e9 to it } }
    }

    @Test
    fun eachLightingProblemIsDiagnosedOnItsFixtureAfterOneSecond() {
        val cases = mapOf(
            "backlit" to FindingCodes.BACKLIT,
            "side_shadow" to FindingCodes.SIDE_SHADOW,
            "colour_cast" to FindingCodes.COLOUR_CAST,
            "dark_scene" to FindingCodes.LOW_LIGHT,
        )
        for ((fixture, code) in cases) {
            val a = advice(fixture)
            val first = a.firstOrNull { it.second.code == code }
            assertTrue(first != null, "$fixture → $code: ${a.map { it.second.code }.distinct()}")
            assertEquals(1.0, first.first, 1 / 15.0 + 1e-9, "$fixture after 1 s")
            assertEquals(Priority.GUIDANCE, first.second.severity)
            // Nothing else fires on these fixtures except what they are about (dark faces may also be backlit-free).
            val others = a.map { it.second.code }.toSet() - code
            assertTrue(others.isEmpty(), "$fixture also gave $others")
        }
        assertEquals("orange", advice("colour_cast").first().second.params["tint"])
    }

    @Test
    fun cleanLightIsQuietAndCaptureDowngradesAdvice() {
        assertTrue(advice("clean").isEmpty())
        assertTrue(advice("backlit", SessionState.CAPTURE).all { it.second.severity == Priority.INFO })
    }
}
