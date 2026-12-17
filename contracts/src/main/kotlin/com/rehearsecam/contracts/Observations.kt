package com.rehearsecam.contracts

import kotlinx.serialization.Serializable

// Observations: produced by Track A, consumed by Track B.
// Coordinates are normalised to [0, 1] in the current camera view unless the name says metres.

@Serializable
data class Lm(val x: Float, val y: Float, val z: Float = 0f, val visibility: Float = 1f)

@Serializable
data class NormRect(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

@Serializable
enum class Gesture { NONE, THUMB_UP, OPEN_PALM, VICTORY, CLOSED_FIST, POINTING_UP }

@Serializable
data class HandObs(
    val landmarks: List<Lm>, // 21
    val isLeft: Boolean,
    val gesture: Gesture,
    val gestureScore: Float,
)

@Serializable
data class FaceObs(val box: NormRect, val leftEyeOpen: Float? = null, val rightEyeOpen: Float? = null)

@Serializable
data class LumaStats(
    val global: Float,
    val face: Float?,
    val background: Float,
    val faceLeftHalf: Float?,
    val faceRightHalf: Float?,
    val clippedHigh: Float,
    val clippedLow: Float,
)

@Serializable
data class ChromaStats(val faceCb: Float?, val faceCr: Float?)

@Serializable
data class ImuObs(val rollDeg: Float, val pitchDeg: Float, val gyroMag: Float, val shock: Boolean)

@Serializable
data class AudioObs(val rmsDb: Float, val clippedFraction: Float, val labels: Map<String, Float>)

@Serializable
data class FrameObs(
    val tNanos: Long,
    val zoomRatio: Float,
    val frontCamera: Boolean,
    val pose: List<Lm>?,        // 33 BlazePose landmarks, image coords
    val poseWorld: List<Lm>?,   // 33, metres, hip-centred
    val hands: List<HandObs>,   // 0..2
    val face: FaceObs?,
    val luma: LumaStats,
    val chroma: ChromaStats,
    val sharpness: Float,       // Laplacian variance, subject ROI
    val imu: ImuObs,
    val audio: AudioObs?,       // null when audio analysis is off
    val subjectMask: NormRect? = null, // segmenter bbox (Travel keep-clear)
    val recordedLandscape: Boolean? = null, // encoded media orientation, filled during review
    val otherPoses: List<List<Lm>> = emptyList(),
    val otherPosesWorld: List<List<Lm>> = emptyList(),
    val objectBox: NormRect? = null,
    val objectLuma: Float? = null,
    val freshHands: Boolean = true, // false when this preview frame reuses a previous hand detection
)
