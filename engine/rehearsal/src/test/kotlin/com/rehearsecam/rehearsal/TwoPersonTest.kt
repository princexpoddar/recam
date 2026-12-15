package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.Profile
import com.rehearsecam.core.contains
import com.rehearsecam.core.union
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TwoPersonTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private fun List<Lm>.shift(dx: Float) = map { it.copy(x = it.x + dx) }

    /** A duet: one dancer still on the left, one sweeping their arms on the right; detection order is random. */
    private fun duet(): Triple<List<FrameObs>, List<List<List<Lm>>>, List<List<List<Lm>>>> {
        val left = frames("clean").map { it.copy(pose = it.pose!!.shift(-0.18f)) }
        val right = frames("dance_armsweep").take(left.size).map { it.copy(pose = it.pose!!.shift(0.40f)) }
        val rnd = Random(5)
        val order = left.indices.map { rnd.nextBoolean() }
        val poses = left.indices.map { i -> listOf(left[i].pose!!, right[i].pose!!).let { if (order[i]) it.reversed() else it } }
        val worlds = left.indices.map { i -> listOf(left[i].poseWorld!!, right[i].poseWorld!!).let { if (order[i]) it.reversed() else it } }
        return Triple(left, poses, worlds)
    }

    @Test
    fun lockKeepsIdentitiesWhateverTheDetectionOrder() {
        val (frames, poses, _) = duet()
        val (a, b) = SubjectLock().split(frames, poses)
        assertTrue(a.all { f -> (f.pose!![23].x + f.pose!![24].x) / 2 < 0.5f }, "person 0 stays the left dancer")
        assertTrue(b.all { f -> (f.pose!![23].x + f.pose!![24].x) / 2 > 0.5f })
    }

    @Test
    fun lockSurvivesTwoPeopleCrossing() {
        // A walks 0.3 → 0.7 while B walks 0.7 → 0.3 over 3 s; they pass each other at 1.5 s.
        val base = frames("clean").take(45)
        val rnd = Random(9)
        val lock = SubjectLock()
        val kept = base.mapIndexed { i, f ->
            val s = i / 44f
            val pa = f.pose!!.shift(-0.2f + 0.4f * s)
            val pb = f.pose!!.shift(0.2f - 0.4f * s).map { it.copy(y = it.y + 0.01f) }
            val dets = if (rnd.nextBoolean()) listOf(pa, pb) else listOf(pb, pa)
            lock.assign(dets, f.tNanos)[0] === pa
        }
        assertTrue(kept.all { it }, "identity kept in ${kept.count { it }} of ${kept.size} frames")
    }

    @Test
    fun aMissingPersonDoesNotStealTheOtherLabel() {
        val f = frames("clean")
        val lock = SubjectLock()
        lock.assign(listOf(f[0].pose!!.shift(-0.2f), f[0].pose!!.shift(0.2f)), f[0].tNanos)
        val out = lock.assign(listOf(f[1].pose!!.shift(0.2f)), f[1].tNanos)
        assertEquals(null, out[0])
        assertTrue(out[1] != null)
    }

    @Test
    fun unionEnvelopeCoversBothDancersAndPlansWider() {
        val (frames, poses, worlds) = duet()
        val (a, b) = SubjectLock().split(frames, poses, worlds)
        assertTrue(a.all { it.poseWorld != null }, "world poses follow their person")
        val planner = RehearsalPlanner(Defaults.shotSpec(Profile.DANCE), Defaults.device)
        val single = planner.plan(a)
        val envA = planner.lastEnvelope!!
        val envB = RehearsalPlanner(Defaults.shotSpec(Profile.DANCE), Defaults.device).also { it.plan(b) }.lastEnvelope!!
        val duo = planner.planUnion(a, b)
        val union = planner.lastEnvelope!!
        val both = envA.union(envB)
        assertTrue(union.contains(both.copy(x0 = both.x0 + 0.005f, y0 = both.y0 + 0.005f, x1 = both.x1 - 0.005f, y1 = both.y1 - 0.005f)), "union $union vs $both")
        assertTrue(duo.zoom < single.zoom || duo.stepBackM > single.stepBackM, "two people need a wider frame: ${duo.zoom} vs ${single.zoom}")
        assertTrue(duo.camera.isNotEmpty())
    }
}
