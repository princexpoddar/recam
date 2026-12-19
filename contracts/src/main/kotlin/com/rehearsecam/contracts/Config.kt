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

@Serializable enum class Medium { PHOTO, VIDEO }
@Serializable enum class Guidance { VISUAL, SPOKEN, QUIET }
@Serializable enum class Subject { PERSON, OBJECT, HELD_OBJECT }
@Serializable enum class Trigger { MANUAL, TIMER, WHEN_READY }
@Serializable enum class VideoStart { MANUAL, TIMER, FRAMED, THUMB }
@Serializable enum class VideoStop { MANUAL, TIMED, PALM }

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
    val medium: Medium? = null,
    val subject: Subject = Subject.PERSON,
    val allowedCrop: List<String> = emptyList(),
    val lockZoom: Boolean = false,
    val lockExposure: Boolean = false,
    val guidance: Guidance = Guidance.SPOKEN,
    val look: String? = null,
    val trigger: Trigger = Trigger.MANUAL,
    val count: Int = 1,
    val objectRegion: NormRect? = null,
    val productView: String = "whole item",
    val fixedOrientation: Boolean = false,
    val customReview: Boolean = false,
    /** Photos only: also save a 9:16 vertical and a 16:9 horizontal cut of each shot, framed on the subject. */
    val bothOrientations: Boolean = false,
    val delaySeconds: Int = 3,
    val videoStart: VideoStart = VideoStart.MANUAL,
    val videoStop: VideoStop = VideoStop.MANUAL,
    // durationS estimates storage. Only an explicit timed stop may limit a recording.
    val stopAfterSeconds: Int? = null,
    val afterThumbSeconds: Int = 0,
) {
    val isPhoto: Boolean get() = medium == Medium.PHOTO || medium == null && profile in setOf(Profile.TRAVEL, Profile.PRODUCT)
    val tracksObject: Boolean get() = subject != Subject.PERSON
}
