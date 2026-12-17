package com.rehearsecam.framing

import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.Margins

/** How problems are announced during a take (report Table 4, "Alert policy"). */
enum class AlertPolicy {
    /** Nothing during the take; everything goes into the report (dance). */
    SILENT_REPORT,
    /** Large visual prompts and haptics, never audio alone (sign). */
    VISUAL_HAPTIC,
    /** A short earcon. */
    EARCON,
    /** Spoken guidance before capture, quiet during it (travel). */
    SPOKEN_BEFORE_CAPTURE,
}

/** Which region auto-exposure and focus meter on. */
enum class MeterTarget { FACE, FACE_AND_HANDS, HANDS, OBJECT }

/** Everything the framing rules need to know about a recording profile. */
data class ProfileSpec(
    val profile: Profile,
    /** BlazePose indices that must stay in frame (R(π) in the report). */
    val required: Set<Int>,
    /** The 21-point hand skeletons must also be in frame when detected (sign). */
    val needsHandDetail: Boolean,
    val margins: Margins,
    val alertPolicy: AlertPolicy,
    val landscape: Boolean,
    val frontCamera: Boolean,
    val preferredFps: Int,
    /** Speech is expected, so a silent microphone is a problem. */
    val speechExpected: Boolean,
    val meter: MeterTarget,
    val tracksObject: Boolean = false,
    val customShot: Boolean = false,
)

/** BlazePose index groups, each named after a body part a person can act on. */
object BodyParts {
    val HEAD = (0..10).toSet()
    val LEFT_ARM = setOf(11, 13)
    val RIGHT_ARM = setOf(12, 14)
    val LEFT_HAND = setOf(15, 17, 19, 21)
    val RIGHT_HAND = setOf(16, 18, 20, 22)
    val LEFT_LEG = setOf(23, 25)
    val RIGHT_LEG = setOf(24, 26)
    val LEFT_FOOT = setOf(27, 29, 31)
    val RIGHT_FOOT = setOf(28, 30, 32)

    /** Every landmark belongs to exactly one group. Keys are the MediaPipe-labelled part names. */
    val GROUPS: Map<String, Set<Int>> = linkedMapOf(
        "head" to HEAD,
        "left_arm" to LEFT_ARM, "right_arm" to RIGHT_ARM,
        "left_hand" to LEFT_HAND, "right_hand" to RIGHT_HAND,
        "left_leg" to LEFT_LEG, "right_leg" to RIGHT_LEG,
        "left_foot" to LEFT_FOOT, "right_foot" to RIGHT_FOOT,
    )

    val FULL_BODY = (0..32).toSet()
    val HEAD_TO_WAIST = (0..24).toSet()
    val FACE = HEAD
    val SHOULDERS = setOf(11, 12)
    val HANDS = LEFT_HAND + RIGHT_HAND
    val FEET = LEFT_FOOT + RIGHT_FOOT

    /** Names a ShotSpec.mustVisible entry may use (from the director's set_shot_spec tool). */
    val NAMED: Map<String, Set<Int>> = mapOf(
        "full_body" to FULL_BODY,
        "torso" to HEAD + SHOULDERS + setOf(23, 24),
        "head_to_waist" to HEAD_TO_WAIST,
        "face" to FACE,
        "head" to HEAD,
        "shoulders" to SHOULDERS,
        "hands" to HANDS,
        "feet" to FEET,
    ) + GROUPS

    /** The group a landmark index belongs to. */
    fun groupOf(index: Int): String = GROUPS.entries.first { index in it.value }.key
}

object Profiles {
    /** Table 4, with margins as fractions of the frame. */
    fun of(profile: Profile): ProfileSpec = when (profile) {
        Profile.DANCE -> ProfileSpec(
            profile, BodyParts.FULL_BODY, needsHandDetail = false,
            margins = Margins.sidesTopBottom(0.08f, 0.06f), alertPolicy = AlertPolicy.SILENT_REPORT,
            landscape = true, frontCamera = false, preferredFps = 60, speechExpected = false, meter = MeterTarget.FACE,
        )
        Profile.SIGN -> ProfileSpec(
            profile, BodyParts.HEAD_TO_WAIST, needsHandDetail = true,
            margins = Margins.uniform(0.15f), alertPolicy = AlertPolicy.VISUAL_HAPTIC,
            landscape = false, frontCamera = true, preferredFps = 30, speechExpected = false, meter = MeterTarget.FACE_AND_HANDS,
        )
        Profile.TALK -> ProfileSpec(
            profile, BodyParts.FACE + BodyParts.SHOULDERS, needsHandDetail = false,
            margins = Margins(left = 0.10f, right = 0.10f, top = 0.10f, bottom = 0.02f), alertPolicy = AlertPolicy.EARCON,
            landscape = false, frontCamera = true, preferredFps = 30, speechExpected = true, meter = MeterTarget.FACE,
        )
        Profile.TRAVEL -> ProfileSpec(
            profile, BodyParts.FULL_BODY, needsHandDetail = false,
            margins = Margins.uniform(0.05f), alertPolicy = AlertPolicy.SPOKEN_BEFORE_CAPTURE,
            landscape = false, frontCamera = false, preferredFps = 30, speechExpected = false, meter = MeterTarget.FACE,
        )
        Profile.COOKING -> ProfileSpec(
            profile, BodyParts.HANDS, needsHandDetail = false,
            margins = Margins.uniform(0.10f), alertPolicy = AlertPolicy.EARCON,
            landscape = true, frontCamera = false, preferredFps = 30, speechExpected = true, meter = MeterTarget.HANDS,
        )
        Profile.PRODUCT -> ProfileSpec(
            profile, BodyParts.HANDS, needsHandDetail = false,
            margins = Margins.uniform(0.10f), alertPolicy = AlertPolicy.EARCON,
            landscape = false, frontCamera = false, preferredFps = 30, speechExpected = true, meter = MeterTarget.OBJECT,
        )
    }

    /**
     * The profile adjusted by a ShotSpec: a non-empty mustVisible replaces the required set with the union of
     * the named sets (unknown names are ignored), and the orientation follows the spec.
     */
    fun forShot(spec: ShotSpec): ProfileSpec {
        val base = of(spec.profile)
        val named = spec.mustVisible.mapNotNull { BodyParts.NAMED[it.lowercase()] }
        val required = if (named.isEmpty()) base.required else named.flatten().toSet()
        val allowed = spec.allowedCrop.flatMap { BodyParts.NAMED[it].orEmpty() }.toSet()
        return base.copy(required = if (spec.tracksObject) emptySet() else required - allowed,
            needsHandDetail = !spec.tracksObject && base.needsHandDetail && allowed.intersect(BodyParts.HANDS).isEmpty(),
            landscape = spec.landscape, tracksObject = spec.tracksObject, customShot = spec.customReview,
            meter = if (spec.tracksObject) MeterTarget.OBJECT else base.meter)
    }
}
