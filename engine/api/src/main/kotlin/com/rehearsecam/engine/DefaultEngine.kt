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
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.RankedPhoto
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.contracts.Utterance
import com.rehearsecam.contracts.VerifyResult

/**
 * The Track B engine. Skeleton only: onFrame returns a neutral decision until the modules land.
 * Each unimplemented method names the TASKS.md task that fills it in.
 */
class DefaultEngine : Engine {
    private var spec: ShotSpec? = null
    private var device: DeviceProfile? = null
    private var lang: Lang = Lang.EN

    override fun configure(spec: ShotSpec, device: DeviceProfile, lang: Lang) {
        this.spec = spec
        this.device = device
        this.lang = lang
    }

    override fun onFrame(obs: FrameObs, state: SessionState): FrameDecision = FrameDecision(
        findings = emptyList(),
        utterances = emptyList(),
        camera = emptyList(),
        fireShutter = false,
        envelope = null,
        safeRegion = NormRect(0f, 0f, 1f, 1f),
    )

    override fun calibrate(frames: List<FrameObs>): BodyCalibration = TODO("B5")
    override fun planFraming(rehearsal: List<FrameObs>, cal: BodyCalibration?): FramingPlan = TODO("B5")
    override fun verify(frames: List<FrameObs>): VerifyResult = TODO("B5")
    override fun rankBurst(frames: List<BurstFrame>): List<RankedPhoto> = TODO("B10")
    override fun review(takeLog: List<FrameObs>): TakeReport = TODO("B7")
    override fun rankTakes(reports: List<TakeReport>): List<Int> = TODO("B12")
    override fun solveReframe(takeLog: List<FrameObs>, aspect: Aspect, srcW: Int, srcH: Int): List<CropKey> = TODO("B12")
    override fun parseCommand(text: String): Command? = TODO("B13")
    override fun render(finding: Finding): Utterance = TODO("B4")
}
