package com.rehearsecam.app

import com.rehearsecam.contracts.Guidance
import com.rehearsecam.contracts.Medium
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.director.ShotPlanner

/**
 * The modes in the camera's carousel. Each groups the engine profiles that frame the same thing, and picks
 * between them by photo or video: full body is Travel for photos and Dance for video, tabletop is Product for
 * photos and Cooking for video. Sign keeps its own mode: framing for signing hands and face, with visual and
 * haptic cues instead of speech, for people who are Deaf or hard of hearing.
 */
internal enum class ShotMode(val label: String) {
    SCENE("Scene"), FULL_BODY("Full body"), PORTRAIT("Portrait"), SIGN("Sign"), TABLETOP("Tabletop");

    companion object {
        fun of(spec: ShotSpec, sceneMode: Boolean): ShotMode = when (spec.profile) {
            Profile.TRAVEL -> if (sceneMode && spec.isPhoto) SCENE else FULL_BODY
            Profile.DANCE -> FULL_BODY
            Profile.TALK -> PORTRAIT
            Profile.SIGN -> SIGN
            Profile.COOKING, Profile.PRODUCT -> TABLETOP
        }

        fun profile(mode: ShotMode, photo: Boolean): Profile = when (mode) {
            SCENE -> Profile.TRAVEL
            FULL_BODY -> if (photo) Profile.TRAVEL else Profile.DANCE
            PORTRAIT -> Profile.TALK
            SIGN -> Profile.SIGN
            TABLETOP -> if (photo) Profile.PRODUCT else Profile.COOKING
        }
    }
}

/** Whether [mode] starts as a photo: Scene always, Sign never (signing is filmed), the rest keep the current choice. */
internal fun ShotMode.startsAsPhoto(current: Boolean) = when (this) { ShotMode.SCENE -> true; ShotMode.SIGN -> false; else -> current }

/** [spec] switched to [mode] and [photo] or video, keeping the user's other choices where the profile allows. */
internal fun ShotSpec.inMode(mode: ShotMode, photo: Boolean): ShotSpec {
    val next = copy(medium = if (photo) Medium.PHOTO else Medium.VIDEO)
    if (mode == ShotMode.TABLETOP && !photo && this.profile == Profile.PRODUCT && objectRegion != null) return next
    val profile = ShotMode.profile(mode, photo)
    if (profile == this.profile) return next
    val moved = ShotPlanner.scene(next, profile)
    // Sign language guidance is visual only; leaving it brings the voice back.
    return when {
        profile == Profile.SIGN -> moved.copy(guidance = Guidance.VISUAL)
        this.profile == Profile.SIGN && moved.guidance == Guidance.VISUAL -> moved.copy(guidance = Guidance.SPOKEN)
        else -> moved
    }
}
