package com.rehearsecam.contracts

import kotlinx.serialization.Serializable

@Serializable
enum class Profile { DANCE, SIGN, TALK, TRAVEL, COOKING, PRODUCT }

@Serializable
enum class CaptureMode { AUTO, NIGHT, HDR, BOKEH, NONE }

@Serializable
enum class Lang { EN, HI }

@Serializable
enum class Aspect { LANDSCAPE_16_9, VERTICAL_9_16 }

@Serializable
enum class SessionState { IDLE, PREFLIGHT, SETUP, REHEARSAL, ARMED, CAPTURE, REVIEW }

@Serializable
data class DeviceProfile(
    val zoomMin: Float,
    val zoomMax: Float,
    val focalLengthMm: Float,
    val sensorWidthMm: Float,
    val analysisWidthPx: Int,
    val evStepSize: Float,
    val evMin: Int,
    val evMax: Int,
    val modes: Set<CaptureMode>,
    val supports60fps: Boolean,
)

@Serializable
enum class LevelMode(val toleranceDegrees: Double) { RELAXED(8.0), STRICT(2.0) }

@Serializable
data class ShotSpec(
    val profile: Profile,
    val mustVisible: List<String>,
    val keepClear: Map<String, NormRect>,
    val landscape: Boolean,
    val style: String? = null,
    val durationS: Int? = null,
    val preset: String? = null,
    val silentDuringTake: Boolean = false,
    val levelMode: LevelMode = LevelMode.STRICT, // Legacy sessions retain their original grading.
)
