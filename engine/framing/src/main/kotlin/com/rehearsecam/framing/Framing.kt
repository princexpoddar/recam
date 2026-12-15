package com.rehearsecam.framing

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

    data class Result(val model: FrameModel, val findings: List<Finding>, val utterances: List<Utterance>)

    fun update(obs: FrameObs, state: SessionState): Result {
        val model = modeler.update(obs)
        val findings = rules.evaluate(model, state)
        return Result(model, findings, speaker.select(findings, obs.tNanos, state))
    }
}
