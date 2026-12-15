package com.rehearsecam.harness.eval

import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.FramingPlan
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.quantile
import com.rehearsecam.harness.Defaults
import com.rehearsecam.harness.synthetic.Scenario
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import com.rehearsecam.harness.synthetic.SyntheticTake
import com.rehearsecam.rehearsal.EnvelopeOptions
import com.rehearsecam.rehearsal.ImageGeom
import com.rehearsecam.rehearsal.RehearsalPlanner
import java.io.PrintStream
import java.util.Locale

/**
 * Re-shoots a synthetic scenario as if a framing plan had been applied: zoom and stepping back scale the image
 * about its centre; the user moves [FramingPlan.shiftRightM] to their right (image left on the rear camera);
 * the phone is raised or lowered by [phoneDy] of the frame height.
 */
object PlanSimulator {
    fun apply(s: Scenario, plan: FramingPlan, phoneDy: Float, device: DeviceProfile, geom: ImageGeom, suffix: String = "planned"): Scenario {
        val cam = s.camera
        val k = (plan.zoom / cam.zoomRatio).toDouble()
        val trueDistance = geom.focalPx(device, cam.zoomRatio) / (cam.scale * geom.heightPx)
        val g = trueDistance / (trueDistance + plan.stepBackM)
        fun about(v: Double, f: Double) = (v - 0.5) * f + 0.5
        val newCam = cam.copy(
            centerX = about(about(cam.centerX, k), g),
            hipY = about(about(cam.hipY, k), g) + phoneDy,
            scale = cam.scale * k * g,
            zoomRatio = plan.zoom,
        )
        val rootShift = -plan.shiftRightM.toDouble()
        return Scenario("${s.name}_$suffix", s.description, s.profile, s.durationS, newCam, s.body, s.withHands, s.keepClear) { t ->
            val spec = s.script(t)
            spec.copy(pose = spec.pose?.let { it.copy(rootX = it.rootX + rootShift) })
        }
    }
}

/** One row of the ablation table. */
data class AblationRow(
    val condition: String,
    val takes: Int,
    val compliantTakes: Int,
    /** Mean fraction of frames with every required part in frame. */
    val inFrame: Double,
    /** Median subject height fraction over all takes. */
    val subjectScale: Double,
)

/**
 * The conditions of Table 10, run on the synthetic movement scenarios. The real take is assumed to resemble the
 * rehearsal (it is the same script, regenerated with a different noise seed).
 *
 *  - **B0** plain camera: the framing the user picked from a static preview (the scenario as scripted).
 *  - **B1** live guidance only: framing planned from the first half-second of standing still, no rehearsal.
 *  - **A1** rehearsal without kinematic extrapolation.
 *  - **A2** rehearsal with max bounds instead of percentiles.
 *  - **Full** rehearsal with extrapolation, percentile bounds and verification (≤ 2 retries).
 */
class Ablation(
    private val device: DeviceProfile = Defaults.device,
    private val scenarios: List<String> = listOf("dance_armsweep", "jump", "side_step", "hand_out"),
) {
    private val rehearsalGen = SyntheticGenerator(seed = 42)
    private val takeGen = SyntheticGenerator(seed = 7)

    val conditions = listOf("B0", "B1", "A1", "A2", "Full")

    fun run(): List<AblationRow> = conditions.map { cond ->
        val takes = scenarios.map { name -> takeFor(cond, Scenarios.byName(name)!!) }
        AblationRow(
            condition = cond,
            takes = takes.size,
            compliantTakes = takes.count { SessionLabels.fromTruth(it, Scenarios.byName(it.name.substringBefore("__"))!!.profile).compliant },
            inFrame = takes.map { inFrameFraction(it) }.average(),
            subjectScale = quantile(takes.flatMap { Metrics.subjectScales(it.frames) }, 0.5).toDouble(),
        )
    }

    /** The real take of scenario [s] under condition [cond]. */
    fun takeFor(cond: String, s: Scenario): SyntheticTake {
        val shot = ShotSpec(s.profile, emptyList(), emptyMap(), landscape = true)
        val geom = ImageGeom.of(device, true)
        val tpose = rehearsalGen.generate(Scenarios.byName("tpose")!!).frames
        fun planner(o: EnvelopeOptions) = RehearsalPlanner(shot, device, Lang.EN, o).also { it.calibrate(tpose) }
        val rehearsal = rehearsalGen.generate(s).frames
        val final: Scenario = when (cond) {
            "B0" -> s
            "B1" -> {
                val p = planner(EnvelopeOptions())
                val plan = p.plan(rehearsal.take(8))
                PlanSimulator.apply(s, plan, p.lastFraming?.imageDy ?: 0f, device, geom)
            }
            "A1", "A2" -> {
                val p = planner(if (cond == "A1") EnvelopeOptions(extrapolate = false) else EnvelopeOptions(qLow = 0.0, qHigh = 1.0))
                val plan = p.plan(rehearsal)
                PlanSimulator.apply(s, plan, p.lastFraming?.imageDy ?: 0f, device, geom)
            }
            "Full" -> {
                val p = planner(EnvelopeOptions())
                var plan = p.plan(rehearsal)
                var cur = PlanSimulator.apply(s, plan, p.lastFraming?.imageDy ?: 0f, device, geom)
                for (round in 1..RehearsalPlanner.MAX_RETRIES + 1) {
                    val v = p.verify(rehearsalGen.generate(cur).frames)
                    if (v.ok) break
                    plan = v.retryPlan ?: break
                    val dy = if (plan.stepBackM > 0f && plan.camera.isEmpty()) 0f else p.lastFraming?.imageDy ?: 0f
                    cur = PlanSimulator.apply(cur, plan, dy, device, geom, "retry$round")
                }
                cur
            }
            else -> error("unknown condition $cond")
        }
        val take = takeGen.generate(final)
        return SyntheticTake("${s.name}__$cond", take.frames, take.truth)
    }

    private fun inFrameFraction(t: SyntheticTake): Double {
        val profile = Scenarios.byName(t.name.substringBefore("__"))!!.profile
        val required = com.rehearsecam.framing.Profiles.of(profile).required
        return t.truth.count { !SessionLabels.outOfFrame(it, required) }.toDouble() / t.truth.size
    }

    companion object {
        fun print(rows: List<AblationRow>, out: PrintStream) {
            out.println("Ablation on synthetic movement takes (Table 10 conditions)")
            out.println("%-6s %-18s %-12s %s".format("Cond.", "Compliant takes", "In frame", "Subject scale"))
            for (r in rows) {
                out.println(
                    "%-6s %-18s %-12s %s".format(
                        r.condition, "${r.compliantTakes}/${r.takes}",
                        String.format(Locale.ROOT, "%.1f %%", r.inFrame * 100),
                        String.format(Locale.ROOT, "%.3f", r.subjectScale),
                    ),
                )
            }
        }
    }
}
