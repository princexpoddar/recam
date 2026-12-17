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
    thresholds: RuleThresholds = RuleThresholds(tiltDeg = shot.levelMode.toleranceDegrees),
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
    val modes: ModePolicy? = device?.let { ModePolicy(shot.profile, it, photo = shot.isPhoto, hasKeepClear = shot.keepClear.isNotEmpty(), objectOnly = shot.tracksObject) }

    data class Result(
        val model: FrameModel,
        val findings: List<Finding>,
        val utterances: List<Utterance>,
        val camera: List<CameraCommand>,
    )

    /** Runs the frame model; the rules see [extra] findings from other engine parts (composition, pose coach) too. */
    fun update(obs: FrameObs, state: SessionState, extra: (FrameModel) -> List<Finding> = { emptyList() }): Result {
        val model = modeler.update(obs)
        val active = state in CONTROL_STATES
        val findings = ArrayList(rules.evaluate(model, state))
        val camera = ArrayList<CameraCommand>(3)
        if (active) {
            val advice = ArrayList(if (profile.tracksObject) emptyList() else lighting.evaluate(obs, state))
            modes?.update(obs, state)?.let { r -> camera += r.camera; advice += r.findings }
            findings += advice.distinctBy { it.code }
            if (!profile.tracksObject || obs.objectBox != null) metering.update(obs)?.let { camera += it }
            exposure?.update(if (profile.tracksObject) obs.objectLuma else obs.luma.face, obs.tNanos)?.let { camera += it }
        }
        findings += extra(model)
        return Result(model, findings, speaker.select(findings, obs.tNanos, state), camera)
    }

    private companion object {
        val CONTROL_STATES = setOf(SessionState.SETUP, SessionState.REHEARSAL, SessionState.ARMED, SessionState.CAPTURE)
    }
}
