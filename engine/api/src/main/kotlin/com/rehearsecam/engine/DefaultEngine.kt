package com.rehearsecam.engine

import com.rehearsecam.contracts.Aspect
import com.rehearsecam.contracts.BodyCalibration
import com.rehearsecam.contracts.BurstFrame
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
import com.rehearsecam.framing.Framing
import com.rehearsecam.framing.Templates
import com.rehearsecam.rehearsal.RehearsalPlanner
import com.rehearsecam.review.Reviewer

/**
 * The Track B engine. onFrame runs the framing rules (B3), guidance (B4), exposure and lighting (B6); mode policy and the shutter
 * come with later tasks. Each unimplemented method names the TASKS.md task that fills it in.
 */
class DefaultEngine : Engine {
    private var spec: ShotSpec? = null
    private var device: DeviceProfile? = null
    private var lang: Lang = Lang.EN
    private var framing: Framing? = null
    private var rehearsal: RehearsalPlanner? = null

    override fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang) {
        this.spec = spec
        this.device = device
        this.lang = lang
        this.framing = Framing(spec, lang, device)
        this.rehearsal = RehearsalPlanner(spec, device, lang)
    }

    override fun onFrame(obs: FrameObs, state: SessionState): FrameDecision {
        val f = checkNotNull(framing) { "configure() must be called before onFrame()" }.update(obs, state)
        return FrameDecision(
            findings = f.findings,
            utterances = f.utterances,
            camera = f.camera,
            fireShutter = false,      // B10
            envelope = f.model.envelope,
            safeRegion = f.model.safeRegion,
        )
    }

    override fun calibrate(frames: List<FrameObs>): BodyCalibration = planner().calibrate(frames)
    override fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?): FramingPlan = planner().plan(rehearsal, cal)
    override fun verify(frames: List<FrameObs>): VerifyResult = planner().verify(frames)

    private fun planner() = checkNotNull(rehearsal) { "configure() must be called first" }
    override fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto> = TODO("B10")
    override fun review(takeLog: List<FrameObs>): TakeReport =
        Reviewer(checkNotNull(spec) { "configure() must be called first" }, lang).review(takeLog)
    override fun rankTakes(reports: List<TakeReport>): List<Int> = TODO("B12")
    override fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey> = TODO("B12")
    override fun parseCommand(text: String): Command? = TODO("B13")
    override fun render(finding: Finding): Utterance =
        Utterance(Templates.render(finding, lang), finding.severity, finding.code)
}
