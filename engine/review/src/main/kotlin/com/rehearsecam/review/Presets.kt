package com.rehearsecam.review

import com.rehearsecam.contracts.Profile

/**
 * A requirement preset (report §5.11, F14, Table C2): minimum fractions of frames for each check, orientation,
 * and whether the submission is a single continuous take (any violation → full retake) or editable
 * (replace the bad segments).
 */
data class Preset(
    val name: String,
    /** Check name → minimum fraction of frames that must pass. Check names are the keys of TakeReport.scores. */
    val minFractions: Map<String, Float>,
    /** Required orientation, or null for either. */
    val landscape: Boolean? = null,
    val singleTake: Boolean,
    /** Longest allowed take, or null. */
    val maxDurationS: Int? = null,
    /** Audio must be present (audible and not clipped) for at least this fraction, or null for no audio rule. */
    val minAudioOk: Float? = null,
)

object Presets {
    /** Table C2: dance competition, single take. */
    val DANCE_COMPETITION = Preset(
        "dance_competition",
        mapOf(Checks.FULL_BODY to 0.99f, Checks.FEET to 0.99f, Checks.FACE to 0.95f),
        landscape = true, singleTake = true, minAudioOk = 0.95f,
    )

    /** Sign-language video guidance (report §5.14, ref [6]): head to waist, both hands and face, good light. */
    val SIGN_VIDEO = Preset(
        "sign_video",
        mapOf(Checks.REQUIRED to 0.98f, Checks.HANDS to 0.98f, Checks.FACE to 0.95f, Checks.EXPOSURE to 0.90f),
        landscape = null, singleTake = true,
    )

    /** A recorded lesson: face visible, voice audible; editable, so bad parts can be replaced. */
    val LESSON = Preset(
        "lesson",
        mapOf(Checks.FACE to 0.90f, Checks.EXPOSURE to 0.85f),
        landscape = null, singleTake = false, minAudioOk = 0.90f,
    )

    /** A short vertical reel: portrait, whole body most of the time, at most 90 s; editable. */
    val REEL = Preset(
        "reel",
        mapOf(Checks.REQUIRED to 0.95f),
        landscape = false, singleTake = false, maxDurationS = 90,
    )

    val ALL = listOf(DANCE_COMPETITION, SIGN_VIDEO, LESSON, REEL).associateBy { it.name }

    /** The preset named in the ShotSpec, else the profile's usual one (or none). */
    fun resolve(name: String?, profile: Profile): Preset? =
        name?.let { ALL[it.lowercase()] } ?: when (profile) {
            Profile.DANCE -> DANCE_COMPETITION
            Profile.SIGN -> SIGN_VIDEO
            Profile.TALK -> LESSON
            else -> null
        }
}

/** Names of the per-check scores in TakeReport.scores (fraction of frames passing, 0..1). */
object Checks {
    /** Every required point of the profile in frame. */
    const val REQUIRED = "required_visible"
    /** All 33 body points in frame. */
    const val FULL_BODY = "full_body"
    /** Heels and toes in frame. */
    const val FEET = "feet"
    /** Face detected. */
    const val FACE = "face"
    /** Both hands detected and inside the frame. */
    const val HANDS = "hands"
    /** Face luminance in a usable band. */
    const val EXPOSURE = "exposure_ok"
    /** Audio neither silent nor clipped (frames with audio only). */
    const val AUDIO = "audio_ok"
    /** Phone not moved after the start. */
    const val STEADY = "steady"
    /** Smart-shutter-style frame quality: sharp, eyes open (§5.12). */
    const val QUALITY = "quality"
}
