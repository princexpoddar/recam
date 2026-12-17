package com.rehearsecam.rehearsal

import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.FramingPlan
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.Utterance
import com.rehearsecam.contracts.VerifyResult
import com.rehearsecam.core.Margins
import com.rehearsecam.core.UserFrame
import com.rehearsecam.core.UserSide
import com.rehearsecam.core.contains
import com.rehearsecam.core.expand
import com.rehearsecam.core.height
import com.rehearsecam.core.width
import com.rehearsecam.framing.FindingCodes
import com.rehearsecam.framing.ProfileSpec
import com.rehearsecam.framing.Profiles
import com.rehearsecam.framing.Templates
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/**
 * Rehearsal mode (report §5.2–5.3): calibrate, learn the envelope from a dry run, plan zoom / distance / shift,
 * then verify on a repeat of the largest move, retrying at most twice with a 10 % larger envelope before falling
 * back to "step back two steps". One instance per session; [plan] and [verify] keep the retry state.
 */
class RehearsalPlanner(
    shot: ShotSpec,
    private val device: DeviceProfile,
    private val lang: Lang = Lang.EN,
    private val options: EnvelopeOptions = EnvelopeOptions(),
    /** Assumed subject distance when it cannot be measured (no full body in view). */
    private val fallbackDistanceM: Double = 2.5,
) {
    val profile: ProfileSpec = Profiles.forShot(shot)
    val geom: ImageGeom = ImageGeom.of(device, shot.landscape)
    private val zoomLocked = shot.lockZoom
    private val margins: Margins = profile.margins

    var calibration: BodyCalibration? = null
        private set
    /** The envelope and plan of the last call, for the HUD and for tests. */
    var lastEnvelope: NormRect? = null
        private set
    var lastFraming: OptimisedFraming? = null
        private set
    private var failedVerifications = 0
    val envelopeOptions: EnvelopeOptions get() = options

    fun calibrate(frames: List<FrameObs>): BodyCalibration = Calibrator.calibrate(frames).also { calibration = it }

    /** Plans framing from a rehearsal. [inflation] > 1 enlarges the envelope (verification retries). */
    fun plan(rehearsal: List<FrameObs>, cal: BodyCalibration? = calibration, inflation: Double = 1.0): FramingPlan {
        if (cal != null) calibration = cal
        val c = calibration ?: Segments.defaults()
        val acc = EnvelopeAccumulator(profile.required, geom, c, options).apply { addAll(rehearsal) }
        return planFromEnvelope(acc.envelope(), rehearsal, inflation)
    }

    /** Plans from several people's envelopes at once (two-person mode, F22). */
    internal fun planFromAccumulators(people: List<EnvelopeAccumulator>, rehearsal: List<FrameObs>, inflation: Double = 1.0): FramingPlan =
        planFromEnvelope(UnionEnvelope.of(people, geom, options), rehearsal, inflation)

    private fun planFromEnvelope(raw: NormRect?, rehearsal: List<FrameObs>, inflation: Double): FramingPlan {
        if (raw == null) return noSubjectPlan(rehearsal)
        val env = if (inflation == 1.0) raw
        else raw.expand((raw.width * (inflation - 1) / 2).toFloat(), (raw.height * (inflation - 1) / 2).toFloat())
        lastEnvelope = env

        val zoom = rehearsal.last().zoomRatio
        val distance = FramingOptimiser.estimateDistance(rehearsal, device, geom) ?: fallbackDistanceM
        val userFrame = UserFrame.forCamera(rehearsal.last().frontCamera)
        val f = FramingOptimiser.optimise(env, margins, zoom, if (zoomLocked) device.copy(zoomMin=zoom, zoomMax=zoom) else device, geom, distance, userFrame)
        lastFraming = f
        return toPlan(f, zoom)
    }

    /**
     * Checks a repeat of the largest movement against the safe region. On failure, returns a retry plan computed
     * from these frames with a 10 % (then 21 %) larger envelope; after two failed retries, "step back two steps".
     */
    fun verify(frames: List<FrameObs>): VerifyResult {
        val c = calibration ?: Segments.defaults()
        val env = EnvelopeAccumulator(profile.required, geom, c, options).apply { addAll(frames) }.envelope()
        lastEnvelope = env
        if (env != null && margins.safeRegion().expand(VERIFY_TOLERANCE, VERIFY_TOLERANCE).contains(env)) {
            failedVerifications = 0
            return VerifyResult(ok = true, retryPlan = null)
        }
        failedVerifications++
        if (failedVerifications > MAX_RETRIES || env == null) {
            failedVerifications = 0
            return VerifyResult(ok = false, retryPlan = stepBackTwoSteps(frames.lastOrNull()?.zoomRatio ?: 1f))
        }
        return VerifyResult(ok = false, retryPlan = plan(frames, inflation = RETRY_GROWTH.pow(failedVerifications)))
    }

    private fun toPlan(f: OptimisedFraming, currentZoom: Float): FramingPlan {
        val say = ArrayList<Finding>()
        if (abs(f.zoom - currentZoom) / currentZoom > 0.05f) {
            say += finding(FindingCodes.ZOOMING, "direction" to if (f.zoom > currentZoom) "in" else "out")
        }
        if (f.stepBackM >= 0.15) say += finding(FindingCodes.DISTANCE, "metres" to m(f.stepBackM), "direction" to "back")
        f.shiftSide?.let { side ->
            say += finding(FindingCodes.SHIFT_X, "metres" to m(f.shiftM), "side" to side.name.lowercase())
        }
        when (f.phone) {
            PhoneHeight.RAISE -> say += finding(FindingCodes.RAISE_PHONE)
            PhoneHeight.LOWER -> say += finding(FindingCodes.LOWER_PHONE)
            PhoneHeight.OK -> {}
        }
        if (say.isEmpty()) say += finding(FindingCodes.READY)
        val shiftRight = when (f.shiftSide) { UserSide.RIGHT -> f.shiftM; UserSide.LEFT -> -f.shiftM; null -> 0.0 }
        return FramingPlan(
            zoom = f.zoom,
            stepBackM = f.stepBackM.toFloat(),
            shiftRightM = shiftRight.toFloat(),
            utterances = say.map { Utterance(Templates.render(it, lang), it.severity, it.code) },
            camera = if (zoomLocked) emptyList() else listOf(CameraCommand.SetZoom(f.zoom)),
        )
    }

    private fun stepBackTwoSteps(zoom: Float): FramingPlan {
        val f = finding(FindingCodes.DISTANCE, "metres" to m(TWO_STEPS_M), "direction" to "back")
        return FramingPlan(zoom, TWO_STEPS_M.toFloat(), 0f, listOf(Utterance(Templates.render(f, lang), f.severity, f.code)), emptyList())
    }

    private fun noSubjectPlan(frames: List<FrameObs>): FramingPlan {
        val f = finding(FindingCodes.SUBJECT_LOST)
        return FramingPlan(frames.lastOrNull()?.zoomRatio ?: 1f, 0f, 0f, listOf(Utterance(Templates.render(f, lang), f.severity, f.code)), emptyList())
    }

    private fun finding(code: String, vararg params: Pair<String, String>) = Finding(code, Priority.GUIDANCE, mapOf(*params))

    private fun m(v: Double) = String.format(Locale.ROOT, "%.2f", v)

    companion object {
        const val MAX_RETRIES = 2
        const val RETRY_GROWTH = 1.10
        /** "Step back two steps": two ordinary steps. */
        const val TWO_STEPS_M = 1.2
        /** Slack for estimation noise when checking the envelope against the safe region. */
        const val VERIFY_TOLERANCE = 0.01f
    }
}
