package com.rehearsecam.contracts

import kotlinx.serialization.Serializable

// Decisions: produced by Track B, executed by Track A.

@Serializable
sealed interface CameraCommand {
    @Serializable data class SetZoom(val ratio: Float) : CameraCommand
    @Serializable data class SetExposureSteps(val steps: Int) : CameraCommand
    @Serializable data class MeterOn(val box: NormRect) : CameraCommand
    @Serializable data class SetMode(val mode: CaptureMode) : CameraCommand
    @Serializable data class LowLightBoost(val on: Boolean) : CameraCommand
    @Serializable data class SetFps(val fps: Int) : CameraCommand
    @Serializable data class SetStabilisation(val on: Boolean) : CameraCommand
}

@Serializable
enum class Priority { CRITICAL, GUIDANCE, INFO }

@Serializable
data class Finding(val code: String, val severity: Priority, val params: Map<String, String> = emptyMap())

@Serializable
data class Utterance(val text: String, val priority: Priority, val findingCode: String)

@Serializable
data class FrameDecision(
    val findings: List<Finding>,
    val utterances: List<Utterance>,  // already rate-limited, already rendered in the chosen Lang
    val camera: List<CameraCommand>,
    val fireShutter: Boolean,
    val envelope: NormRect?,          // for HUD overlay
    val safeRegion: NormRect,         // for HUD overlay
    val framingReady: Boolean = false,
)

@Serializable
data class BodyCalibration(val segmentsM: Map<String, Float>, val heightM: Float)

@Serializable
data class FramingPlan(
    val zoom: Float,
    val stepBackM: Float,
    val shiftRightM: Float,
    val utterances: List<Utterance>,
    val camera: List<CameraCommand>,
)

@Serializable
data class VerifyResult(val ok: Boolean, val retryPlan: FramingPlan?)

@Serializable
data class BurstFrame(val index: Int, val obs: FrameObs)

@Serializable
data class RankedPhoto(val index: Int, val score: Float, val reason: String)

@Serializable
data class Issue(
    val startMs: Long,
    val endMs: Long,
    val code: String,
    val part: String?,
    val severity: Priority,
)

@Serializable
data class TakeReport(
    val scores: Map<String, Float>,
    val issues: List<Issue>,
    val presetPassed: Boolean?,
    val recommendation: String,
    val inMs: Long,
    val outMs: Long,
    val takeScore: Float,
)

@Serializable
data class CropKey(
    val tNanos: Long,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rollDeg: Float,
)

/** Fixed voice grammar (report §5.8). */
@Serializable
sealed interface Command {
    @Serializable data object Start : Command
    @Serializable data object Stop : Command
    @Serializable data object Again : Command
    @Serializable data object Rehearse : Command
    @Serializable data object Check : Command
    @Serializable data object Closer : Command
    @Serializable data object Wider : Command
    @Serializable data class Photos(val n: Int) : Command
}
