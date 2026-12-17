package com.rehearsecam.compose

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Gesture
import com.rehearsecam.contracts.HandObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.FrameModeler
import com.rehearsecam.framing.Profiles
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Bursts
import com.rehearsecam.harness.synthetic.Scenario
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ComposeTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames

    /** The clean scenario shot a little wider: full body ≈ 0.69 of the frame, inside travel's 5 % margins. */
    private fun portrait(): List<FrameObs> {
        val s = Scenarios.byName("clean")!!
        return gen.generate(Scenario(s.name, s.description, Profile.TRAVEL, s.durationS, s.camera.copy(scale = 0.40), s.body, s.withHands, s.keepClear, s.script)).frames
    }
    private val device = Defaults.device
    private fun shot(p: Profile = Profile.TRAVEL, keep: Map<String, NormRect> = emptyMap()) = ShotSpec(p, emptyList(), keep, landscape = false)
    private fun scorer(p: Profile = Profile.TRAVEL, keep: Map<String, NormRect> = emptyMap()) = CompositionScorer(Profiles.forShot(shot(p, keep)), keep)

    @Test fun intentionalHandCropKeepsFeetProtected() {
        val shot = shot(Profile.DANCE).copy(mustVisible=listOf("full_body"),allowedCrop=listOf("hands"))
        val spec = Profiles.forShot(shot)
        val hands = com.rehearsecam.framing.BodyParts.HANDS
        val foot = com.rehearsecam.framing.BodyParts.LEFT_FOOT
        assertTrue(spec.required.intersect(hands).isEmpty())
        assertTrue(spec.required.containsAll(foot))
        val modeler = FrameModeler(spec)
        val base = portrait()[30]
        fun clipped(points: Set<Int>) = base.copy(pose=base.pose!!.mapIndexed { i,p -> if (i in points) p.copy(y=-.3f) else p })
        assertTrue(modeler.update(clipped(hands)).requiredOut.isEmpty())
        assertTrue(modeler.update(clipped(hands+foot)).requiredOut.any { it.index in foot })
    }

    @Test fun productShutterAcceptsTheTrackedObjectWithoutHumanLandmarks() {
        val spec = shot(Profile.PRODUCT).copy(subject = com.rehearsecam.contracts.Subject.OBJECT)
        val modeler = FrameModeler(Profiles.forShot(spec))
        val pd = PhotoDirector(spec,device)
        val box = NormRect(.3f,.25f,.7f,.75f)
        val sequence = portrait().take(25).map { it.copy(pose=null, poseWorld=null,face=null,hands=emptyList(),
            objectBox=box,sharpness=140f,imu=com.rehearsecam.contracts.ImuObs(0f,0f,0f,false)) }
        assertTrue(sequence.any { pd.onFrame(modeler.update(it), SessionState.ARMED).fire })
        assertFalse(modeler.update(sequence.last().copy(objectBox=null)).subjectPresent)
        assertTrue(modeler.update(sequence.last()).requiredInSafe)
    }

    // ---------------------------------------------------------------- Eq. 9 features

    @Test
    fun everyFeatureRespondsToItsOwnRule() {
        val s = scorer()
        val pose = portrait()[30].pose!!
        val f0 = s.features(pose)
        assertEquals(1f, f0.inSafe)
        assertEquals(1f, f0.keepClear, "no keep-clear region")
        assertEquals(1f, f0.leading, "no gaze or motion")

        fun shifted(dx: Float, dy: Float = 0f) = pose.map { it.copy(x = it.x + dx, y = it.y + dy) }
        fun zoomed(k: Float) = pose.map { it.copy(x = (it.x - 0.5f) * k + 0.5f, y = (it.y - 0.5f) * k + 0.5f) }
        // (i) pushed against the edge → parts leave the safe region.
        assertTrue(s.features(shifted(0.45f)).inSafe < 0.8f)
        // (ii) height: zooming out makes the subject smaller than the 0.7 portrait target.
        assertTrue(s.features(zoomed(0.6f)).height < f0.height)
        // (iii) body axis on a thirds line scores higher than centred.
        assertTrue(s.features(shifted(-0.5f + 1f / 3f)).thirds > f0.thirds)
        // (iv) headroom: moving the head to the very top loses it.
        val top = CompositionScorer.headTop(pose)
        assertTrue(s.features(shifted(0f, 0.01f - top)).headroom < 0.5f)
        assertEquals(1f, s.features(shifted(0f, 0.08f - top)).headroom)
        // (v) a joint on the crop line.
        val kneeOnEdge = pose[25].y.let { 1f - it }
        assertTrue(s.features(shifted(0f, kneeOnEdge)).joints < 1f)
        // (vi) looking right: more room on the right is better.
        assertTrue(s.features(shifted(-0.15f), direction = 1).leading > s.features(shifted(0.15f), direction = 1).leading)
        // (vii) keep-clear: covering the landmark, or zooming it out of view, is penalised.
        val keep = mapOf("landmark" to NormRect(0.75f, 0.30f, 0.98f, 0.90f))
        val ks = scorer(keep = keep)
        assertEquals(1f, ks.features(pose).keepClear)
        assertTrue(ks.features(shifted(0.35f)).keepClear < 0.5f)
        assertTrue(ks.features(pose, keepClearNow = mapOf("landmark" to NormRect(0.9f, 0.2f, 1.3f, 1.0f))).keepClear < 0.5f)
    }

    // ---------------------------------------------------------------- smart zoom

    @Test
    fun smartZoomWidensWhenTheFeetTouchTheMargin() {
        // Full body at 1× is ~0.79 of the frame with the feet inside travel's 5 % margin: zoom out a little.
        val z = SmartZoom(scorer(), device, landscape = false)
        val r = assertNotNull(z.search(frames("clean")[30]))
        assertTrue(r.gain > 0.05f, "gain ${r.gain}")
        assertEquals(0.8f, r.zoom)
        assertEquals(1f, r.features.inSafe)
        assertTrue(r.zoom in device.zoomMin..device.zoomMax)
    }

    @Test
    fun smartZoomLeavesAWellFramedPortraitAlone() {
        val r = assertNotNull(SmartZoom(scorer(), device, landscape = false).search(portrait()[30]))
        assertTrue(r.gain <= 0.05f, "gain ${r.gain} at zoom ${r.zoom}")
    }

    @Test
    fun smartZoomMovesTheSubjectOffTheLandmark() {
        // The subject has walked into the landmark's area; the best candidate asks them to step back left.
        val keep = mapOf("landmark" to NormRect(0.75f, 0.30f, 0.98f, 0.90f))
        val z = SmartZoom(scorer(keep = keep), device, landscape = false)
        val obs = frames("travel_keep_clear").last()
        val r = assertNotNull(z.search(obs))
        assertTrue(r.gain > 0.05f, "clear gain ${r.gain}")
        assertTrue(r.imageDx < 0f, "subject should move toward image left: ${r.imageDx}")
        val f = assertNotNull(r.shiftFinding)
        assertEquals(FindingCodes.SHIFT_X, f.code)
        assertEquals("right", f.params["side"], "rear camera: image left is the user's right")
        assertTrue(r.shiftM in 0.3f..2.0f, "metres ${r.shiftM}")
        assertTrue(r.features.keepClear > 0.8f)
    }

    @Test
    fun smartZoomIsStableOnAGoodFrame() {
        val keep = mapOf("landmark" to NormRect(0.75f, 0.30f, 0.98f, 0.90f))
        val pd = PhotoDirector(shot(keep = keep), device)
        val modeler = FrameModeler(Profiles.forShot(shot(keep = keep)), keepClear = keep)
        val outs = frames("travel_keep_clear").take(14).map { pd.onFrame(modeler.update(it), SessionState.SETUP) }
        assertTrue(outs.all { it.camera.isEmpty() || it.camera.single() is CameraCommand.SetZoom })
        assertTrue(outs.count { it.camera.isNotEmpty() } <= 1, "at most one zoom change in the first second")
    }

    // ---------------------------------------------------------------- burst ranking (Eq. 12)

    @Test
    fun burstFixtureReturnsTopThreeWithReasons() {
        val ranker = BurstRanker(Profiles.forShot(shot()), scorer())
        val top = ranker.rank(Bursts.portrait(gen))
        assertEquals(listOf(2, 5, 3), top.map { it.index })
        assertTrue(top.zipWithNext().all { (a, b) -> a.score >= b.score })
        assertEquals("Whole body in frame, sharp.", top[0].reason)
        assertTrue(top[2].reason.contains("cut off"), top[2].reason)
        assertTrue(top.all { it.reason.endsWith(".") })
    }

    @Test
    fun eachFlawCostsWhatEq12Says() {
        val ranker = BurstRanker(Profiles.forShot(shot()), scorer())
        val b = Bursts.portrait(gen)
        val q = b.map { ranker.quality(it.obs, 150f) }
        assertEquals(0.08f, q[0].eyes, 1e-6f, "the less open eye counts")
        assertEquals(40f / 150f, q[1].sharp, 1e-4f)
        assertEquals(1f, q[2].complete)
        assertTrue(q[3].complete < 1f)
        assertTrue(q[4].exposure < 0.5f)
        assertEquals(0.9f, q[5].sharp, 1e-4f)
        val p = q[2]
        assertEquals(0.30f * p.complete + 0.20f * p.eyes + 0.20f * p.sharp + 0.15f * p.comp + 0.15f * p.exposure, p.q, 1e-6f)
    }

    @Test
    fun hindiReasons() {
        val ranker = BurstRanker(Profiles.forShot(shot()), scorer(), Lang.HI)
        assertEquals("पूरा शरीर फ़्रेम में, साफ़।", ranker.rank(Bursts.portrait(gen)).first().reason)
    }

    // ---------------------------------------------------------------- smart shutter

    private fun shutterRun(frames: List<FrameObs>, state: SessionState = SessionState.ARMED, poseOk: Boolean? = null): List<Pair<Double, SmartShutter.Decision>> {
        val modeler = FrameModeler(Profiles.forShot(shot()))
        val sh = SmartShutter()
        return frames.map { it.tNanos / 1e9 to sh.update(modeler.update(it), poseOk, auto = state == SessionState.ARMED) }
    }

    @Test
    fun shutterFiresAfter300msOfEverythingRight() {
        val fired = shutterRun(portrait()).filter { it.second.fire }
        assertTrue(fired.isNotEmpty())
        assertTrue(fired.first().first in 0.3..0.5, "first at ${fired.first().first}")
        assertEquals(SmartShutter.Why.AUTO, fired.first().second.why)
        assertTrue(fired.zipWithNext().all { (a, b) -> b.first - a.first >= 3.0 - 1e-9 }, "refractory between bursts")
    }

    @Test
    fun shutterWaitsForEachCondition() {
        val clean = portrait()
        fun neverFires(fs: List<FrameObs>, poseOk: Boolean? = null) = shutterRun(fs, poseOk = poseOk).none { it.second.fire }
        assertTrue(neverFires(clean.map { it.copy(face = it.face!!.copy(leftEyeOpen = 0.1f)) }), "eyes")
        assertTrue(neverFires(clean.map { it.copy(sharpness = 30f) }), "sharpness")
        assertTrue(neverFires(clean, poseOk = false), "pose template")
        assertTrue(neverFires(frames("dance_armsweep")), "motion")
        assertTrue(neverFires(frames("hand_out").drop(45).take(30)), "framing (hand out 3–5 s)")
        assertFalse(neverFires(clean, poseOk = true))
    }

    @Test
    fun victoryGestureFiresAfter700msEvenBeforeArming() {
        val victory = HandObs(List(21) { Lm(0.5f, 0.5f) }, isLeft = false, gesture = Gesture.VICTORY, gestureScore = 0.9f)
        val fs = frames("dance_armsweep").map { it.copy(hands = listOf(victory)) } // moving: auto would never fire
        val fired = shutterRun(fs, state = SessionState.SETUP).filter { it.second.fire }
        assertEquals(SmartShutter.Why.GESTURE, fired.first().second.why)
        assertEquals(0.7, fired.first().first, 0.07)
        assertTrue(shutterRun(portrait(), state = SessionState.SETUP).none { it.second.fire }, "no auto before arming")
    }

    // ---------------------------------------------------------------- engine wiring

    @Test
    fun photoDirectorFiresOnlyWhenArmed() {
        val pd = PhotoDirector(shot(), device)
        val modeler = FrameModeler(Profiles.forShot(shot()))
        val setup = portrait().map { pd.onFrame(modeler.update(it), SessionState.SETUP) }
        assertTrue(setup.none { it.fire })
        val armed = portrait().map { it.copy(tNanos = it.tNanos + 10_000_000_000L) }.map { pd.onFrame(modeler.update(it), SessionState.ARMED) }
        assertTrue(armed.any { it.fire })
    }
}
