package com.rehearsecam.perception

import com.rehearsecam.contracts.Lm
import org.junit.Assert.*
import org.junit.Test

class PoseGuideTest {
    private val aspect = 9f / 16f

    /** A full 33-landmark pose built from a template placed in the frame. */
    private fun posed(template: PoseTemplate, edit: (MutableMap<Int, Pair<Float, Float>>) -> Unit = {}): List<Lm> {
        val joints = PoseGuide.place(template, null, aspect).toMutableMap().also(edit)
        return List(33) { i -> joints[i]?.let { Lm(it.first, it.second) } ?: Lm(0f, 0f, visibility = 0f) }
    }

    @Test fun strikingThePoseScoresNearFull() {
        val hips = requireNotNull(PoseGuide.byId("hips"))
        val match = requireNotNull(PoseGuide.match(hips, posed(hips), aspect))
        assertTrue("score ${match.score}", match.score >= 95)
        assertNull(match.tip)
    }

    @Test fun aDifferentPoseScoresLowAndSaysWhatToChange() {
        val victory = requireNotNull(PoseGuide.byId("victory"))
        val hips = requireNotNull(PoseGuide.byId("hips"))
        val match = requireNotNull(PoseGuide.match(victory, posed(hips), aspect))
        assertTrue("score ${match.score}", match.score < 60)
        assertTrue("tip ${match.tip}", match.tip!!.startsWith("Raise your"))
    }

    @Test fun oneArmOffNamesThatArm() {
        val wave = requireNotNull(PoseGuide.byId("wave"))
        val down = requireNotNull(PoseGuide.byId("lean"))
        // The person's arms are both down: the waving (right) arm is the one to raise.
        val match = requireNotNull(PoseGuide.match(wave, posed(down), aspect))
        assertTrue("tip ${match.tip}", match.tip!!.contains("right"))
    }

    @Test fun hiddenArmsGiveNoScore() {
        val hips = requireNotNull(PoseGuide.byId("hips"))
        val pose = posed(hips).mapIndexed { i, l -> if (i in 13..16) l.copy(visibility = 0f) else l }
        assertNull(PoseGuide.match(hips, pose, aspect))
    }

    @Test fun theOutlineFollowsThePerson() {
        val hips = requireNotNull(PoseGuide.byId("hips"))
        val person = posed(hips).map { if (it.visibility > 0f) it.copy(x = it.x - .2f) else it }
        val placed = PoseGuide.place(hips, person, aspect)
        assertEquals(.3f, (placed[PoseGuide.L_HIP]!!.first + placed[PoseGuide.R_HIP]!!.first) / 2, .01f)
    }
}
