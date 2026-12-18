package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.FramingPlan
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.Margins
import com.rehearsecam.core.UserFrame
import com.rehearsecam.core.UserSide
import com.rehearsecam.core.contains
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.Profiles
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Bp
import com.rehearsecam.harness.synthetic.Scenario
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import com.rehearsecam.harness.synthetic.SyntheticTake
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RehearsalTest {
    private val gen = SyntheticGenerator()
    private val device = Defaults.device
    private val dance = ShotSpec(Profile.DANCE, emptyList(), emptyMap(), landscape = true)
    private val geom = ImageGeom.of(device, landscape = true)
    private val safe = Profiles.of(Profile.DANCE).margins.safeRegion()

    private fun take(name: String) = gen.generate(Scenarios.byName(name)!!)
    private fun planner() = RehearsalPlanner(dance, device, Lang.EN)
    private fun cal() = Calibrator.calibrate(take("tpose").frames)

    /**
     * Re-shoots [s] as if [plan] had been applied: zoom and step back scale the image about its centre, and the
     * user moves [FramingPlan.shiftRightM] to their right (image left on the rear camera), and the phone is raised or
     * lowered by [phoneDy] of the frame height.
     */
    private fun applyPlan(s: Scenario, plan: FramingPlan, phoneDy: Float = 0f): Scenario {
        val cam = s.camera
        val k = plan.zoom / cam.zoomRatio
        val trueDistance = geom.focalPx(device, cam.zoomRatio) / (cam.scale * geom.heightPx)
        val g = trueDistance / (trueDistance + plan.stepBackM)
        fun about(v: Double, f: Double) = (v - 0.5) * f + 0.5
        val newCam = cam.copy(
            centerX = about(about(cam.centerX, k.toDouble()), g),
            hipY = about(about(cam.hipY, k.toDouble()), g) + phoneDy,
            scale = cam.scale * k * g,
            zoomRatio = plan.zoom,
        )
        val rootShift = -plan.shiftRightM.toDouble()
        return Scenario(s.name + "_planned", s.description, s.profile, s.durationS, newCam, s.body, s.withHands, s.keepClear) { t ->
            val spec = s.script(t)
            spec.copy(pose = spec.pose?.let { it.copy(rootX = it.rootX + rootShift) })
        }
    }

    /** Fraction of frames whose true required points all lie inside [region]. */
    private fun SyntheticTake.fractionInside(region: NormRect): Double =
        truth.count { lms -> lms != null && lms.all { region.contains(it) } }.toDouble() / truth.size

    @Test
    fun calibrationRecoversSegmentLengthsFromTheTPose() {
        val c = cal()
        assertEquals(0.30f, c.segmentsM["upper_arm"]!!, 0.01f)
        assertEquals(0.27f, c.segmentsM["forearm"]!!, 0.01f)
        assertEquals(0.45f, c.segmentsM["thigh"]!!, 0.015f)
        assertEquals(0.43f, c.segmentsM["shin"]!!, 0.015f)
        assertEquals(0.40f, c.segmentsM["shoulder_width"]!!, 0.01f)
        assertTrue(c.heightM in 1.6f..2.0f, "height ${c.heightM}")
        // No usable frames → typical proportions.
        assertEquals(Segments.defaults().segmentsM, Calibrator.calibrate(emptyList()).segmentsM)
    }

    @Test
    fun imageScaleMatchesTheCamera() {
        val sigma = Extrapolator(geom, cal()).scale(take("clean").frames[10])!!
        assertEquals(0.46, sigma, 0.46 * 0.05) // generator: 0.46 frame heights per metre
    }

    @Test
    fun extrapolatedWristIsRecoveredOnTheArmSweep() {
        val t = take("dance_armsweep")
        val ex = Extrapolator(geom, cal())
        var checked = 0
        for ((i, f) in t.frames.withIndex()) {
            if (f.pose!![Bp.RIGHT_WRIST].visibility >= 0.5f) continue
            val est = ex.extrapolate(f, ex.scale(f))[Bp.RIGHT_WRIST] ?: continue
            val truth = t.truth[i]!![Bp.RIGHT_WRIST]
            val err = hypot((est.x - truth.x) * geom.aspect, est.y - truth.y)
            assertTrue(err < 0.03f, "frame $i: error $err (est ${est.x},${est.y} truth ${truth.x},${truth.y})")
            assertTrue(est.x < 0.02f, "the estimate is beyond the left edge")
            checked++
        }
        val hidden = t.frames.count { it.pose!![Bp.RIGHT_WRIST].visibility < 0.5f }
        assertTrue(checked >= hidden * 0.9, "extrapolated $checked of $hidden hidden-wrist frames")
    }

    @Test
    fun anOccludedWristInMidFrameIsNotExtrapolated() {
        val f = take("clean").frames[10]
        val pose = f.pose!!.toMutableList().also { it[Bp.RIGHT_WRIST] = it[Bp.RIGHT_WRIST].copy(visibility = 0.1f) }
        val occluded = f.copy(pose = pose)
        val ex = Extrapolator(geom, cal())
        assertNull(ex.extrapolate(occluded, ex.scale(occluded))[Bp.RIGHT_WRIST])
        assertNotNull(ex.extrapolate(occluded, ex.scale(occluded))[HEAD_TOP])
    }

    @Test
    fun percentileEnvelopeIgnoresASingleFrameGlitchButMaxBoundsDoNot() {
        val frames = take("clean").frames.toMutableList()
        val glitched = frames[40].pose!!.toMutableList().also { it[Bp.LEFT_WRIST] = Lm(0.98f, 0.5f, visibility = 0.9f) }
        frames[40] = frames[40].copy(pose = glitched)
        val required = Profiles.of(Profile.DANCE).required
        fun env(o: EnvelopeOptions) = EnvelopeAccumulator(required, geom, cal(), o).apply { addAll(frames) }.envelope()!!
        val robust = env(EnvelopeOptions())
        val maxBounds = env(EnvelopeOptions(qLow = 0.0, qHigh = 1.0))
        assertTrue(robust.x1 < 0.8f, "robust ${robust.x1}")
        assertTrue(maxBounds.x1 > 0.95f, "max ${maxBounds.x1}")
    }

    @Test
    fun extrapolationWidensTheEnvelopeToTheRealReach() {
        val t = take("dance_armsweep")
        val required = Profiles.of(Profile.DANCE).required
        val withEx = EnvelopeAccumulator(required, geom, cal()).apply { addAll(t.frames) }.envelope()!!
        val without = EnvelopeAccumulator(required, geom, cal(), EnvelopeOptions(extrapolate = false)).apply { addAll(t.frames) }.envelope()!!
        assertTrue(withEx.x0 < without.x0 - 0.02f, "with ${withEx.x0}, without ${without.x0}")
        assertTrue(withEx.x0 < -0.03f, "the envelope extends past the left edge")
    }

    @Test
    fun armSweepPlanPutsTheWholeEnvelopeInsideTheSafeRegion() {
        val sc = Scenarios.byName("dance_armsweep")!!
        val p = planner()
        p.calibrate(take("tpose").frames)
        val plan = p.plan(gen.generate(sc).frames)
        // The planned envelope fits the safe region.
        assertTrue(safe.contains(p.lastFraming!!.predictedEnvelope), "${p.lastFraming}")
        // The user is asked to move to their left (subject is left of centre in the image = user's right side).
        assertTrue(plan.shiftRightM < -0.3f, "shift ${plan.shiftRightM}")
        assertTrue(plan.utterances.any { it.findingCode == FindingCodes.SHIFT_X && it.text.contains("to your left") }, "${plan.utterances}")
        // Re-shoot with the plan applied: the whole body (true positions) stays in the safe region.
        val after = gen.generate(applyPlan(sc, plan, p.lastFraming!!.imageDy))
        val bb = after.truth.filterNotNull().flatten().let { a -> "x ${a.minOf { it.x }}..${a.maxOf { it.x }} y ${a.minOf { it.y }}..${a.maxOf { it.y }}" }
        val bb0 = gen.generate(sc).truth.filterNotNull().flatten().let { a -> "x ${a.minOf { it.x }}..${a.maxOf { it.x }} y ${a.minOf { it.y }}..${a.maxOf { it.y }}" }
        assertTrue(after.fractionInside(safe) >= 0.97, "inside safe ${after.fractionInside(safe)} plan=$plan env=${p.lastEnvelope} fr=${p.lastFraming} truthAfter=$bb truthBefore=$bb0")
        assertTrue(after.fractionInside(NormRect(0f, 0f, 1f, 1f)) == 1.0, "never out of frame")
        // And verification passes.
        assertTrue(p.verify(after.frames).ok)
    }

    @Test
    fun jumpConvergesThroughTheVerificationLoop() {
        // At the top of a jump the elbows leave the frame too, so the wrists cannot be extrapolated from the
        // first rehearsal (one-level chains, §5.2). Verification catches it and the retry widens the frame.
        var sc = Scenarios.byName("jump")!!
        val p = planner()
        p.calibrate(take("tpose").frames)
        var plan = p.plan(gen.generate(sc).frames)
        assertTrue(plan.zoom < 1f || plan.stepBackM > 0f, "must widen: $plan")
        var rounds = 0
        while (true) {
            sc = applyPlan(sc, plan, p.lastFraming!!.imageDy)
            val after = gen.generate(sc)
            val v = p.verify(after.frames)
            rounds++
            if (v.ok) {
                assertTrue(after.fractionInside(safe) >= 0.95, "inside safe ${after.fractionInside(safe)}")
                assertEquals(1.0, after.fractionInside(NormRect(0f, 0f, 1f, 1f)), "never out of frame")
                break
            }
            assertTrue(rounds <= RehearsalPlanner.MAX_RETRIES, "did not converge: ${v.retryPlan}")
            plan = v.retryPlan!!
        }
        assertTrue(rounds >= 1)
    }

    @Test
    fun cleanStandingSubjectGetsZoomedIn() {
        val p = planner()
        val plan = p.plan(take("clean").frames, cal())
        assertTrue(plan.zoom > 1.0f, "zoom ${plan.zoom}")
        assertEquals(0f, plan.stepBackM)
    }

    @Test
    fun optimiserStepsBackWhenTheWidestZoomIsNotEnough() {
        val noWide = device.copy(zoomMin = 1f)
        val env = NormRect(-0.2f, 0.1f, 1.2f, 0.9f) // 1.4 wide at zoom 1
        val m = Margins.sidesTopBottom(0.08f, 0.06f)
        val f = FramingOptimiser.optimise(env, m, 1f, noWide, geom, 2.0, UserFrame.REAR)
        assertEquals(1f, f.zoom)
        val s = 1.4 / 0.84
        assertEquals(2.0 * (s - 1), f.stepBackM, 1e-3)
        assertTrue(m.safeRegion().contains(f.predictedEnvelope))
    }

    @Test
    fun optimiserClampsZoomInAtTheDeviceMaximum() {
        val env = NormRect(0.49f, 0.49f, 0.51f, 0.51f)
        val f = FramingOptimiser.optimise(env, Margins.uniform(0.1f), 1f, device.copy(zoomMax = 3f), geom, 2.0, UserFrame.REAR)
        assertEquals(3f, f.zoom)
        assertNull(f.shiftSide)
    }

    @Test
    fun shiftDirectionUsesTheUsersFrame() {
        val env = NormRect(0.05f, 0.1f, 0.35f, 0.9f) // subject on the image left
        val m = Margins.uniform(0.05f)
        val rear = FramingOptimiser.optimise(env, m, 1f, device, geom, 2.5, UserFrame.REAR)
        assertEquals(UserSide.LEFT, rear.shiftSide) // must appear further right = user's left
        assertTrue(rear.shiftM > 0.15)
    }

    @Test
    fun distanceEstimateMatchesTheSyntheticCamera() {
        val d = FramingOptimiser.estimateDistance(take("clean").frames, device, geom)!!
        val trueD = geom.focalPx(device, 1f) / (0.46 * geom.heightPx)
        assertEquals(trueD, d, trueD * 0.2) // the report's ±20 % target
    }

    @Test
    fun verificationRetriesTwiceThenFallsBackToTwoSteps() {
        val p = planner()
        p.calibrate(take("tpose").frames)
        val unplanned = take("dance_armsweep").frames // the wrist still leaves the frame
        val r1 = p.verify(unplanned)
        val r2 = p.verify(unplanned)
        val r3 = p.verify(unplanned)
        assertTrue(!r1.ok && !r2.ok && !r3.ok)
        assertTrue(r2.retryPlan!!.zoom < r1.retryPlan!!.zoom, "the second retry widens more: ${r1.retryPlan!!.zoom} → ${r2.retryPlan!!.zoom}")
        assertEquals(RehearsalPlanner.TWO_STEPS_M.toFloat(), r3.retryPlan!!.stepBackM)
        assertEquals("Take a step back, about two steps.", r3.retryPlan!!.utterances.single().text)
        // The counter resets after the fallback.
        assertTrue(p.verify(unplanned).retryPlan!!.stepBackM < RehearsalPlanner.TWO_STEPS_M.toFloat())
    }

    @Test
    fun noSubjectGivesNoPlan() {
        val empty = take("subject_lost").frames.filter { it.pose == null }
        val plan = planner().plan(empty, cal())
        assertEquals(FindingCodes.SUBJECT_LOST, plan.utterances.single().findingCode)
    }

    @Test
    fun hindiPlanSpeaksHindi() {
        val p = RehearsalPlanner(dance, device, Lang.HI)
        val plan = p.plan(take("dance_armsweep").frames, cal())
        assertTrue(plan.utterances.all { Regex("[\\u0900-\\u097F]").containsMatchIn(it.text) }, "${plan.utterances}")
    }

    @Suppress("unused")
    private fun FrameObs.t() = tNanos / 1e9
}
