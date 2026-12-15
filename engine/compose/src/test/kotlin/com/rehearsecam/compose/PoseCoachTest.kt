package com.rehearsecam.compose

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.FrameModeler
import com.rehearsecam.framing.Profiles
import com.rehearsecam.framing.Templates
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PoseCoachTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private fun template(n: String) = PoseLibrary.all.getValue(n)
    private val ones = DoubleArray(33) { 1.0 }

    @Test
    fun procrustesRemovesPositionScaleAndRotation() {
        val q = template("arms_up").points
        val a = 0.8; val th = 0.7
        val moved = q.map { Lm((a * (cos(th) * it.x - sin(th) * it.z) + 0.3).toFloat(), (a * it.y - 0.1).toFloat(), (a * (sin(th) * it.x + cos(th) * it.z) + 2.0).toFloat()) }
        val fit = Procrustes.fit(moved, q, ones)
        assertEquals(0.0, fit.d, 1e-6)
        assertTrue(Procrustes.fit(template("front_relaxed").points, q, ones).d > 0.05)
    }

    @Test
    fun jacobiFindsEigenpairs() {
        val m = arrayOf(doubleArrayOf(2.0, 1.0), doubleArrayOf(1.0, 2.0))
        val (vals, vecs) = Procrustes.jacobiEigen(m)
        assertEquals(listOf(1.0, 3.0), vals.sorted().map { Math.round(it * 1e9) / 1e9 })
        val k = vals.indices.maxBy { vals[it] }
        assertEquals(Math.abs(vecs[0][k]), Math.abs(vecs[1][k]), 1e-9)
    }

    @Test
    fun similarityIsHighInThePoseAndLowOutOfIt() {
        fun sim(fixture: String, t: String) = PoseCoach(template(t)).update(frames(fixture)[30], SessionState.SETUP).similarity!!
        assertTrue(sim("clean", "front_relaxed") > 0.95, "in pose: ${sim("clean", "front_relaxed")}")
        assertTrue(sim("shoulder_turned", "front_relaxed") < 0.8, "turned: ${sim("shoulder_turned", "front_relaxed")}")
        assertTrue(sim("chin_down", "front_relaxed") < 0.8, "chin: ${sim("chin_down", "front_relaxed")}")
        assertTrue(sim("clean", "arms_up") < 0.2)
    }

    @Test
    fun errorsAreChargedToTheGroupThatCausesThem() {
        val coach = PoseCoach(template("front_relaxed"))
        coach.update(frames("shoulder_turned")[30], SessionState.SETUP)
        val r = coach.groupResiduals(coach.lastFit!!)
        assertTrue(r.getValue("shoulders") > 10 * maxOf(r.getValue("legs"), r.getValue("arms"), r.getValue("head")), "$r")
    }

    @Test
    fun shoulderTurnedFixtureGivesTurnYourShoulders() {
        val coach = PoseCoach(template("front_relaxed"))
        val out = frames("shoulder_turned").map { coach.update(it, SessionState.SETUP) }
        val c = assertNotNull(out.last().correction)
        assertEquals(FindingCodes.POSE, c.code)
        assertEquals("shoulders", c.params["joint"])
        assertEquals(Priority.GUIDANCE, c.severity)
        assertEquals("Turn your shoulders a little toward the camera.", Templates.render(c, Lang.EN))
        assertEquals(false, out.last().ok)
    }

    @Test
    fun eachDeviationGetsItsOwnCorrection() {
        fun joint(fixture: String, t: String) = PoseCoach(template(t)).update(frames(fixture)[30], SessionState.SETUP).correction?.params?.get("joint")
        assertEquals("chin", joint("chin_down", "front_relaxed"))
        assertEquals("shoulders_away", joint("clean", "three_quarter"))
        assertEquals("arms_up", joint("clean", "arms_up"))
        assertEquals("arms", joint("tpose", "front_relaxed"))
        assertTrue(joint("clean", "hand_on_hip") in setOf("arms", "arms_up"), "hand on hip is an arm correction")
        assertNull(joint("clean", "front_relaxed"), "no correction in pose")
    }

    @Test
    fun oneCorrectionAtATimeAtMostEvery2500ms() {
        val coach = PoseCoach(template("front_relaxed"))
        // Alternate between two wrong poses every 0.5 s for 6 s.
        val a = frames("shoulder_turned"); val b = frames("chin_down")
        val seq = (0 until 90).map { i -> (if ((i / 7) % 2 == 0) a else b)[i % a.size].copy(tNanos = i * 66_666_667L) }
        val said = seq.map { coach.update(it, SessionState.SETUP).correction?.params?.get("joint") to it.tNanos }
        val changes = said.zipWithNext().filter { (x, y) -> x.first != y.first }.map { it.second.second }
        assertTrue(changes.zipWithNext().all { (x, y) -> y - x >= 2_500_000_000L }, "changes at ${changes.map { it / 1e9 }}")
        assertTrue(said.all { it.first != null })
    }

    @Test
    fun theShutterWaitsForThePose() {
        val shot = ShotSpec(Profile.TRAVEL, emptyList(), emptyMap(), landscape = false, style = "front_relaxed")
        val pd = PhotoDirector(shot, Defaults.device)
        assertEquals("front_relaxed", pd.coach?.template?.name)
        val modeler = FrameModeler(Profiles.forShot(shot))
        fun wider(fs: List<FrameObs>) = fs.map { f -> f.copy(pose = f.pose!!.map { it.copy(x = (it.x - 0.5f) * 0.85f + 0.5f, y = (it.y - 0.5f) * 0.85f + 0.5f) }) }
        val turned = wider(frames("shoulder_turned")).map { pd.onFrame(modeler.update(it), SessionState.ARMED) }
        assertTrue(turned.none { it.fire })
        assertTrue(turned.last().findings.any { it.code == FindingCodes.POSE })
        val square = wider(frames("clean")).map { it.copy(tNanos = it.tNanos + 6_000_000_000L) }.map { pd.onFrame(modeler.update(it), SessionState.ARMED) }
        assertTrue(square.any { it.fire }, "fires once in the pose")
    }

    @Test
    fun libraryHasTemplatesPerScene() {
        assertEquals(4, PoseLibrary.forProfile(Profile.TRAVEL).size)
        assertTrue(PoseLibrary.forProfile(Profile.DANCE).isEmpty())
        assertTrue(PoseLibrary.all.values.all { it.points.size == 33 })
    }
}
