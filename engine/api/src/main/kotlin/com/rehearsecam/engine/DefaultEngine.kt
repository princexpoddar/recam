package com.rehearsecam.engine

import com.rehearsecam.contracts.Aspect
import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.BurstFrame
import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.Command
import com.rehearsecam.contracts.CropKey
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Engine
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameDecision
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.FramingPlan
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.RankedPhoto
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.contracts.Utterance
import com.rehearsecam.contracts.VerifyResult
import com.rehearsecam.compose.PhotoDirector
import com.rehearsecam.framing.Framing
import com.rehearsecam.grammar.Grammar
import com.rehearsecam.framing.ShotKind
import com.rehearsecam.framing.Templates
import com.rehearsecam.rehearsal.RehearsalPlanner
import com.rehearsecam.review.Reviewer
import com.rehearsecam.review.TakeRanking
import com.rehearsecam.reframe.Reframer
import com.rehearsecam.framing.Profiles

/**
 * The Track B engine. onFrame runs the framing rules (B3), guidance (B4), exposure and lighting (B6), modes (B9) and,
 * for photo shots, smart zoom, the pose coach and the smart shutter (B10, B11). Review, ranking, reframing and the voice
 * grammar come from B7, B12 and B13.
 */
class DefaultEngine : Engine {
    private var spec: ShotSpec? = null
    private var device: DeviceProfile? = null
    private var lang: Lang = Lang.EN
    private var framing: Framing? = null
    private var rehearsal: RehearsalPlanner? = null
    private var photo: PhotoDirector? = null

    override fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang) {
        this.spec = spec
        this.device = device
        this.lang = lang
        this.framing = Framing(spec, lang, device)
        this.rehearsal = RehearsalPlanner(spec, device, lang)
        this.photo = if (spec.isPhoto) PhotoDirector(spec, device, lang) else null
    }

    override fun onFrame(obs: FrameObs, state: SessionState): FrameDecision {
        var photoOut: PhotoDirector.Out? = null
        val f = checkNotNull(framing) { "configure() must be called before onFrame()" }.update(obs, state) { model ->
            photo?.onFrame(model, state)?.also { photoOut = it }?.findings.orEmpty()
        }
        return FrameDecision(
            findings = f.findings,
            utterances = f.utterances,
            camera = (f.camera + photoOut?.camera.orEmpty()).filterNot { (it is CameraCommand.SetZoom && spec?.lockZoom == true) || (it is CameraCommand.SetExposureSteps && spec?.lockExposure == true) },
            fireShutter = photoOut?.fire == true,
            envelope = f.model.envelope,
            safeRegion = f.model.safeRegion,
            framingReady = f.model.subjectPresent && f.model.requiredInSafe &&
                f.model.keepClearOverlap.values.none { it > .30f },
        )
    }

    override fun calibrate(frames: List<FrameObs>): BodyCalibration = planner().calibrate(frames)
    override fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?): FramingPlan = planner().plan(rehearsal, cal)
    override fun verify(frames: List<FrameObs>): VerifyResult = planner().verify(frames)

    private fun planner() = checkNotNull(rehearsal) { "configure() must be called first" }
    override fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto> {
        val s = checkNotNull(spec) { "configure() must be called first" }
        return (photo ?: PhotoDirector(s, checkNotNull(device), lang)).rankBurst(frames)
    }
    override fun review(takeLog: List<FrameObs>): TakeReport =
        Reviewer(checkNotNull(spec) { "configure() must be called first" }, lang).review(takeLog)
    override fun rankTakes(reports: List<TakeReport>): List<Int> = TakeRanking.rank(reports)
    override fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey> =
        Reframer(Profiles.forShot(checkNotNull(spec) { "configure() must be called first" })).solve(takeLog, aspect, srcW, srcH)
    override fun parseCommand(text: String): Command? = Grammar.parse(text)
    override fun render(finding: Finding): Utterance =
        Utterance(Templates.render(finding, lang), finding.severity, finding.code)
}
