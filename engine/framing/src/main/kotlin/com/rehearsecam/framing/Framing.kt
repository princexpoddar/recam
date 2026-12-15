package com.rehearsecam.framing

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.contracts.Utterance

/** One session's fast-loop framing: FrameObs → FrameModel → findings → utterances. Use one instance per ShotSpec. */
class Framing(
    shot: ShotSpec,
    lang: Lang = Lang.EN,
    /** Needed for exposure control; without it no exposure commands are produced. */
    device: DeviceProfile? = null,
    thresholds: RuleThresholds = RuleThresholds(),
) {
    val profile: ProfileSpec = Profiles.forShot(shot)
    private val modeler = FrameModeler(profile, keepClear = shot.keepClear)
    private val rules = RuleEngine(
        profile,
        silentDuringTake = shot.silentDuringTake || profile.alertPolicy == AlertPolicy.SILENT_REPORT,
        th = thresholds,
    )

    private val speaker = Speaker(lang, profile.alertPolicy)
    private val exposure = device?.let { ExposureController(it) }
    private val metering = MeteringTracker(profile.meter)
    private val lighting = LightingAdvisor()

    data class Result(
        val model: FrameModel,
        val findings: List<Finding>,
        val utterances: List<Utterance>,
        val camera: List<CameraCommand>,
    )

    fun update(obs: FrameObs, state: SessionState): Result {
        val model = modeler.update(obs)
        val active = state in CONTROL_STATES
        val findings = rules.evaluate(model, state) + if (active) lighting.evaluate(obs, state) else emptyList()
        val camera = ArrayList<CameraCommand>(2)
        if (active) {
            metering.update(obs)?.let { camera += it }
            exposure?.update(obs.luma.face, obs.tNanos)?.let { camera += it }
        }
        return Result(model, findings, speaker.select(findings, obs.tNanos, state), camera)
    }

    private companion object {
        val CONTROL_STATES = setOf(SessionState.SETUP, SessionState.REHEARSAL, SessionState.ARMED, SessionState.CAPTURE)
    }
}
