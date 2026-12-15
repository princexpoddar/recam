package com.rehearsecam.harness.eval

import com.rehearsecam.compose.CompositionWeights
import com.rehearsecam.compose.PhotoDirector
import com.rehearsecam.compose.PoseCoach
import com.rehearsecam.compose.PoseLibrary
import com.rehearsecam.compose.ShutterThresholds
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.OneEuroFilter
import com.rehearsecam.core.VisibilityHysteresis
import com.rehearsecam.framing.AlertPolicy
import com.rehearsecam.framing.ExposureController
import com.rehearsecam.framing.LightingThresholds
import com.rehearsecam.framing.MeteringTracker
import com.rehearsecam.framing.MeterTarget
import com.rehearsecam.framing.ModeThresholds
import com.rehearsecam.framing.Profiles
import com.rehearsecam.framing.RuleThresholds
import com.rehearsecam.framing.Speaker
import com.rehearsecam.harness.Defaults
import com.rehearsecam.reframe.PathSolver
import com.rehearsecam.reframe.ReframeOptions
import com.rehearsecam.rehearsal.EnvelopeOptions
import com.rehearsecam.rehearsal.RehearsalPlanner
import com.rehearsecam.review.TrimThresholds
import java.io.File
import java.util.Locale

/**
 * The thresholds file (Appendix E, B14): every tunable of the engine with its current value, read from the code's
 * defaults, next to the report's initial value and tuning method. Written to `engine/THRESHOLDS.md` by
 * `./gradlew :engine:harness:run --args=thresholds`; a harness test fails when the file and the code disagree.
 */
object Thresholds {
    const val FILE = "THRESHOLDS.md"

    private class Row(val parameter: String, val value: String, val report: String, val where: String, val method: String)

    private fun f(v: Number) = String.format(Locale.ROOT, "%s", v)
    private fun pct(v: Double) = Math.round(v * 100).toString()
    private fun ms(v: Long) = if (v % 1000 == 0L) "${v / 1000} s" else "$v ms"

    fun markdown(): String {
        val vis = VisibilityHysteresis(33)
        val euro = OneEuroFilter()
        val rules = RuleThresholds()
        val env = EnvelopeOptions()
        val w = CompositionWeights()
        val coach = PoseCoach(PoseLibrary.all.values.first())
        val solver = PathSolver()
        val reframe = ReframeOptions()
        val exposure = ExposureController(Defaults.device)
        val metering = MeteringTracker(MeterTarget.FACE)
        val light = LightingThresholds()
        val modes = ModeThresholds()
        val speaker = Speaker(Lang.EN, AlertPolicy.SPOKEN_BEFORE_CAPTURE)
        val shutter = ShutterThresholds()
        val photo = PhotoDirector(ShotSpec(Profile.TRAVEL, emptyList(), emptyMap(), false), Defaults.device)
        val trim = TrimThresholds()

        val margins = Profile.entries.joinToString("; ") { p ->
            val m = Profiles.of(p).margins
            "${p.name.lowercase()} ${f(m.left)}/${f(m.right)}/${f(m.top)}/${f(m.bottom)}"
        }

        val appendixE = listOf(
            Row("Visibility in / out", "${f(vis.inAbove)} / ${f(vis.outBelow)} (out after ${vis.outFrames} frames)", "0.6 / 0.4", "core `VisibilityHysteresis`", "Maximise F1 on labelled edge frames"),
            Row("Out-of-frame persistence", "${ms(rules.outLogMs)} log / ${ms(rules.outAlertMs)} alert", "300 ms log / 1 s alert", "framing `RuleThresholds`", "False alerts vs missed events"),
            Row("Envelope percentile", "${pct(env.qLow)}st / ${pct(env.qHigh)}th, padding ${f(env.paddingM)} m", "1st / 99th", "rehearsal `EnvelopeOptions`", "Ablation A2 (`ablate`)"),
            Row("Profile margins (l/r/t/b)", margins, "Table 4", "framing `Profiles`", "Real takes per profile"),
            Row(
                "Composition weights (Eq. 9)",
                "safe ${f(w.inSafe)}, height ${f(w.height)}, thirds ${f(w.thirds)}, headroom ${f(w.headroom)}, joints ${f(w.joints)}, leading ${f(w.leading)}, keep-clear ${f(w.keepClear)}; λ ${f(w.lambda)}",
                "Equal", "compose `CompositionWeights`", "Pairwise preferences",
            ),
            Row("Pose similarity τ, threshold", "τ = ${f(coach.tau)}, ${f(coach.threshold)}", "τ = 0.05, 0.8", "compose `PoseCoach`", "Template matching on recorded poses"),
            Row("Reframe α, β, dead zone", "α ${f(solver.alpha)}, β ${f(solver.beta)}, dead zone ±${pct(reframe.deadZoneFraction)} % of the crop (central ${pct(reframe.deadZoneFraction * 2)} %)", "tuned per aspect", "reframe `PathSolver`, `ReframeOptions`", "Visual review of exports (`reframe` CSV)"),
            Row("Phone displaced", "> ${f(rules.movedDeg)}°", "> 2°", "framing `RuleThresholds.movedDeg`", "Bump tests"),
        )

        val engine = listOf(
            Row("1€ filter", "min cutoff ${f(euro.minCutoff)}, β ${f(euro.beta)}, d cutoff ${f(euro.dCutoff)}", "—", "core `OneEuroFilter`", "Jitter vs lag on recorded takes"),
            Row("Subject lost", "${ms(rules.lostAlertMs)} alert", "—", "framing `RuleThresholds`", "False alerts vs missed events"),
            Row("Tilt", "> ${f(rules.tiltDeg)}° for ${ms(rules.tiltAlertMs)}", "—", "framing `RuleThresholds`", "Bump tests"),
            Row("Light drift", "face outside ${f(rules.lightLow)}–${f(rules.lightHigh)} for ${ms(rules.lightAlertMs)}", "—", "framing `RuleThresholds`", "Lamp on / off takes"),
            Row("Audio", "silence < ${f(rules.silenceDb)} dB for ${ms(rules.silenceAlertMs)}; clipping > ${f(rules.clipFraction * 100)} % for ${ms(rules.clipAlertMs)}; wind > ${f(rules.windScore)} for ${ms(rules.windAlertMs)}", "—", "framing `RuleThresholds`", "Recorded audio cases"),
            Row("Keep-clear blocked", "> ${f(rules.keepClearOverlap * 100)} % for ${ms(rules.keepClearAlertMs)}", "—", "framing `RuleThresholds`", "Travel takes"),
            Row("Exposure (Eq. 10)", "target ${f(exposure.target)}, band ${f(exposure.bandLow)}–${f(exposure.bandHigh)}, κ ${f(exposure.kappa)}, every ${ms(exposure.periodMs)}, ≤ 1 step", "band 0.45–0.55", "framing `ExposureController`", "Convergence without pumping"),
            Row("Metering re-send", "face moves > ${f(metering.moveFraction * 100)} % of the width", "10 %", "framing `MeteringTracker`", "—"),
            Row("Lighting advisor", "backlight bg − face > ${f(light.backlightDiff)} and face < ${f(light.backlightFaceMax)}; side shadow > ${f(light.sideShadowRatio)}×; skin Cb ${f(light.skinCb.start)}…${f(light.skinCb.endInclusive)}, Cr ${f(light.skinCr.start)}…${f(light.skinCr.endInclusive)}; low light < ${f(light.lowLightGlobal)}; ${ms(light.persistMs)}", "backlight 0.25 / 0.35, shadow 1.8", "framing `LightingThresholds`", "Labelled lighting set"),
            Row("Modes (Table 6)", "low light < ${f(modes.lowLuma)} (leave > ${f(modes.lowLumaExit)}); HDR > ${f(modes.hdrHigh * 100)} % high and > ${f(modes.hdrLow * 100)} % low clipped; bokeh height > ${f(modes.bokehHeight)}; still < ${f(modes.stillSpeed)}/s; static gyro < ${f(modes.staticGyro)}; hold ${ms(modes.holdMs)}", "Table 6", "framing `ModeThresholds`", "Per-device checks"),
            Row("Speech rate", "guidance gap ${ms(speaker.guidanceGapMs)}, repeat after ${ms(speaker.repeatMs)}", "2.5 s", "framing `Speaker`", "User study"),
            Row("Smart zoom", "search every ${ms(photo.searchEveryMs)}, settle ${ms(photo.settleMs)}, min gain ${f(photo.minGain)}", "—", "compose `PhotoDirector`", "Photo set"),
            Row("Smart shutter", "hold ${ms(shutter.holdMs)}; victory ${ms(shutter.gestureHoldMs)} at ≥ ${f(shutter.gestureScore)}; eyes ≥ ${f(shutter.eyesOpen)}; speed < ${f(shutter.maxSpeed)}/s; sharpness ≥ ${f(shutter.minSharpness)}; refractory ${ms(shutter.refractoryMs)}", "300 ms, 0.7 s", "compose `ShutterThresholds`", "Photo set"),
            Row("Verification", "tolerance ${f(RehearsalPlanner.VERIFY_TOLERANCE)}, ≤ ${RehearsalPlanner.MAX_RETRIES} retries, envelope × ${f(RehearsalPlanner.RETRY_GROWTH)} per retry, fallback ${f(RehearsalPlanner.TWO_STEPS_M)} m back", "2 retries, +10 %", "rehearsal `RehearsalPlanner`", "Rehearsal takes"),
            Row("Auto-trim", "within ${f(trim.nearMark * 100)} % of the mark, still < ${f(trim.stillSpeed)}/s for ${ms(trim.settleMs)}; approach at ${f(trim.approachGrowth)}× torso (from ${f(trim.approachStart)}×); left for ${ms(trim.leftMs)}", "10 %, 0.5 s", "review `TrimThresholds`", "Real walk-in / walk-out takes"),
            Row("Reframe crop", "padding ${f(reframe.padding)}, ≤ ${f(reframe.maxCrop)}× crop, sized for p${pct(reframe.sizeQuantile)}, envelope weight ${f(reframe.envelopeWeight)}", "≤ 2× crop", "reframe `ReframeOptions`", "Visual review of exports"),
        )

        fun table(rows: List<Row>) = buildString {
            appendLine("| Parameter | Current value | Report | Where | Tuning method |")
            appendLine("|---|---|---|---|---|")
            for (r in rows) appendLine("| ${r.parameter} | ${r.value} | ${r.report} | ${r.where} | ${r.method} |")
        }

        return buildString {
            appendLine("# Engine thresholds")
            appendLine()
            appendLine("Generated by `./gradlew :engine:harness:run --args=thresholds` from the code defaults; a harness test fails when")
            appendLine("this file and the code disagree. To change a value, change the code default, then regenerate.")
            appendLine()
            appendLine("## Appendix E parameters")
            appendLine()
            append(table(appendixE))
            appendLine()
            appendLine("## Other engine thresholds")
            appendLine()
            append(table(engine))
            appendLine()
            append(NOTES)
        }
    }

    fun write(engineDir: File): File = File(engineDir, FILE).also { it.writeText(markdown()) }

    private val NOTES = """
        |## Tuning notes
        |
        |Everything above was set on synthetic fixtures only. Each needs re-tuning on real recordings by the method in its row.
        |
        |1. **Pose τ is 0.008, not the report's 0.05.** Both point sets are scaled to unit weighted RMS and d is divided
        |   by Σw, so d is dimensionless and about ten times smaller than an unnormalised residual. A 25° chin tuck gives
        |   d ≈ 0.0025 (sim 0.73) and a 45° shoulder twist d ≈ 0.014 (sim 0.17); noise-free poses in the template give 1.0.
        |   Real landmarks jitter by 1–2 cm. Re-tune τ so a held pose stays ≥ 0.8.
        |2. **Composition weights are not equal.** With equal weights, the synthetic search traded a cut-off foot for a
        |   better thirds line. Containment (3) and keep-clear (2) therefore dominate. Tune with pairwise preferences once
        |   the labelled photo set exists.
        |3. **Reframe α and β are per frame at 15 Hz.** The data term scales with the frame interval, the velocity term
        |   with its inverse and the acceleration term with its inverse cube. For logs at r Hz, multiply α by (r/15)² and
        |   β by (r/15)⁴ to keep the same smoothness in seconds. The envelope bound is soft (weight 100), so the crop
        |   eases into the source edge instead of stopping dead; the crop-inside-source bound is hard.
        |4. **Envelope percentiles.** On synthetic takes, A2 (max bounds) is as compliant as Full and frames only
        |   slightly looser (subject 0.791 vs 0.794), because synthetic landmarks have no glitches. The percentile
        |   advantage should show on real data; check with `ablate` on labelled recordings.
        |5. **Visibility 0.6 / 0.4 is untested at the boundary.** Synthetic visibility is ~0.93 in frame and ~0.08 out,
        |   so the hysteresis band never matters there. Tune it on labelled edge frames, where MediaPipe's visibility
        |   falls off gradually.
        |6. **Per-second labels over-count short repeated excursions** (the jump's hands, ~0.33 s at each of six peaks,
        |   merge into one 0–8 s labelled interval). Keep the 500 ms event threshold in Table 11, but label real dance
        |   takes with this in mind.
        |7. **Pose corrections use hierarchical residuals** (legs and shoulders against the hips, arms against their
        |   shoulder, head against the neck). The plain global residual of Eq. 11 blamed a shoulder twist on the legs.
        |   The group weights (hips 4, legs 2, shoulders 3, face 0.5, arms 0.6, fingers 0.1, feet 0.3) shape both the
        |   fit and the choice of correction.
        |""".trimMargin()
}
