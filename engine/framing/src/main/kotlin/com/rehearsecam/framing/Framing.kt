package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec

/** One session's fast-loop framing: FrameObs → FrameModel → findings. Use one instance per ShotSpec. */
class Framing(
    shot: ShotSpec,
    thresholds: RuleThresholds = RuleThresholds(),
) {
    val profile: ProfileSpec = Profiles.forShot(shot)
    private val modeler = FrameModeler(profile, keepClear = shot.keepClear)
    private val rules = RuleEngine(
        profile,
        silentDuringTake = shot.silentDuringTake || profile.alertPolicy == AlertPolicy.SILENT_REPORT,
        th = thresholds,
    )

    data class Result(val model: FrameModel, val findings: List<Finding>)

    fun update(obs: FrameObs, state: SessionState): Result {
        val model = modeler.update(obs)
        return Result(model, rules.evaluate(model, state))
    }
}
