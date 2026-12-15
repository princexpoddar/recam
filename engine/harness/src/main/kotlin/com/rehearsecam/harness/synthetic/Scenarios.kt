package com.rehearsecam.harness.synthetic

import com.rehearsecam.contracts.AudioObs
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A scripted take: [script] says what happens at time t (seconds). */
class Scenario(
    val name: String,
    val description: String,
    val profile: Profile,
    val durationS: Double,
    val camera: CameraModel = CameraModel(),
    val body: Body = Body(),
    val withHands: Boolean = true,
    /** Keep-clear regions the scenario is designed for (goes into the ShotSpec when replaying). */
    val keepClear: Map<String, NormRect> = emptyMap(),
    val script: (t: Double) -> FrameSpec,
)

private val MUSIC = AudioObs(rmsDb = -22f, clippedFraction = 0f, labels = mapOf("Music" to 0.8f))
private val SPEECH = AudioObs(rmsDb = -28f, clippedFraction = 0f, labels = mapOf("Speech" to 0.7f))

/** 0 → 1 → 0 smoothly over [period] seconds. */
private fun wave(t: Double, period: Double) = (1 - cos(2 * PI * t / period)) / 2

/** Ramps 0 → 1 between [t0] and [t1], clamped. */
private fun ramp(t: Double, t0: Double, t1: Double) = ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0)

/**
 * The fixed synthetic fixture set (TASKS.md B1). Each scenario is tuned so the event it is named after
 * really happens in the image (checked by SyntheticGeneratorTest).
 */
object Scenarios {
    val all: List<Scenario> = listOf(
        Scenario(
            "clean", "Standing still, relaxed, fully in frame. Every detector should stay quiet.",
            Profile.DANCE, 6.0,
        ) { FrameSpec(BodyPose(), audio = MUSIC) },

        Scenario(
            "tpose", "1 s relaxed, then a 2 s T-pose for calibration, fully in frame.",
            Profile.DANCE, 4.0,
        ) { t ->
            val a = 10 + 80 * ramp(t, 0.6, 1.0)
            FrameSpec(BodyPose(leftArmDeg = a, rightArmDeg = a))
        },

        Scenario(
            "dance_armsweep",
            "Subject left of centre sweeps both arms up to ~105° every 3 s while swaying; " +
                "the right wrist (image left) leaves the frame at the top of each sweep.",
            Profile.DANCE, 10.0, camera = CameraModel(centerX = 0.22),
        ) { t ->
            val a = 20 + 85 * wave(t, 3.0)
            FrameSpec(BodyPose(leftArmDeg = a, rightArmDeg = a, rootX = 0.08 * sin(2 * PI * t / 4.0)), audio = MUSIC)
        },

        Scenario(
            "side_step", "Steps 1.2 m to the image right over 2 s, holds, steps back; the left arm crosses the right edge.",
            Profile.DANCE, 9.0,
        ) { t ->
            val x = 1.2 * (ramp(t, 1.0, 3.0) - ramp(t, 6.0, 8.0))
            FrameSpec(BodyPose(rootX = x), audio = MUSIC)
        },

        Scenario(
            "jump", "Jumps 0.35 m every 1.5 s with arms raised; hands and head top leave through the top edge.",
            Profile.DANCE, 8.0,
        ) { t ->
            val lift = 0.35 * max(0.0, sin(2 * PI * t / 1.5))
            val arms = 10 + 155 * (lift / 0.35)
            FrameSpec(BodyPose(leftArmDeg = arms, rightArmDeg = arms, legSpreadDeg = 4 + 6 * lift / 0.35, rootLift = lift), audio = MUSIC)
        },

        Scenario(
            "hand_out", "Subject near the right edge raises the left arm to 95° from 3.0 s to 5.0 s; the left hand is out of frame for 2 s.",
            Profile.DANCE, 8.0,
        ) { t ->
            val up = if (t >= 3.0 && t < 5.0) 95.0 else 10.0
            FrameSpec(BodyPose(leftArmDeg = up, rootX = 0.8), audio = MUSIC)
        },

        Scenario(
            "subject_lost", "Subject walks out of view: no pose from 3.0 s to 4.5 s.",
            Profile.DANCE, 8.0,
        ) { t -> FrameSpec(if (t >= 3.0 && t < 4.5) null else BodyPose(), audio = MUSIC) },

        Scenario(
            "phone_bump", "At 4.0 s the stand is bumped: one shock frame, gyro spike, roll settles at 3.2°.",
            Profile.DANCE, 8.0,
        ) { t ->
            val bumped = t >= 4.0
            val atBump = t >= 4.0 && t < 4.0 + 1 / 15.0
            FrameSpec(
                BodyPose(),
                rollDeg = if (bumped) 3.2 else 0.3,
                gyroMag = if (atBump) 2.5 else 0.01,
                shock = atBump,
                audio = MUSIC,
            )
        },

        Scenario(
            "dark_scene", "Low light: scene luma ≈ 0.07, many crushed shadows, low sharpness.",
            Profile.TALK, 6.0,
        ) { FrameSpec(BodyPose(), scene = Scene.DARK) },

        Scenario(
            "backlit", "Bright window behind the subject: background much brighter than the face.",
            Profile.TALK, 6.0,
        ) { FrameSpec(BodyPose(), scene = Scene.BACKLIT) },

        Scenario(
            "side_shadow", "Light from one side: the subject's left face half is 2.6× brighter than the right.",
            Profile.TALK, 5.0,
        ) { FrameSpec(BodyPose(), scene = Scene.SIDE_LIT) },

        Scenario(
            "colour_cast", "Warm tungsten light: the face is strongly orange.",
            Profile.TALK, 5.0,
        ) { FrameSpec(BodyPose(), scene = Scene.WARM_CAST) },

        Scenario(
            "shoulder_turned", "Travel portrait: upper body turned 45° (left shoulder toward the camera), hips square.",
            Profile.TRAVEL, 5.0,
        ) { FrameSpec(BodyPose(shoulderYawDeg = 45.0)) },

        Scenario(
            "chin_down", "Travel portrait: standing square with the chin tucked down 25°.",
            Profile.TRAVEL, 5.0,
        ) { FrameSpec(BodyPose(headPitchDeg = 25.0)) },

        Scenario(
            "walk_in_out",
            "Recording starts with the subject off-frame right; walks in (0–1.5 s), settles (1.5–2.5 s), dances " +
                "(2.5–7 s), walks 2.6 m to the phone (7–8.5 s) and is then too close to be detected.",
            Profile.DANCE, 10.0,
        ) { t ->
            when {
                t >= 8.5 -> FrameSpec(null, audio = MUSIC)
                t >= 7.0 -> FrameSpec(BodyPose(), approachM = 2.6 * ramp(t, 7.0, 8.5), audio = MUSIC)
                else -> {
                    val arms = if (t in 2.5..7.0) 10 + 60 * abs(sin(2 * PI * (t - 2.5) / 2.0)) else 10.0
                    FrameSpec(BodyPose(leftArmDeg = arms, rightArmDeg = arms, rootX = 2.0 * (1 - ramp(t, 0.0, 1.5))), audio = MUSIC)
                }
            }
        },

        Scenario(
            "audio_silence", "Talking head whose microphone goes silent (−60 dBFS) from 2.0 s.",
            Profile.TALK, 8.0,
        ) { t ->
            FrameSpec(
                BodyPose(),
                audio = if (t >= 2.0) AudioObs(rmsDb = -60f, clippedFraction = 0f, labels = mapOf("Silence" to 0.9f)) else SPEECH,
            )
        },

        Scenario(
            "audio_clipping", "Speaker too close to the microphone: 3 % of samples clip from 3.0 s to 5.0 s.",
            Profile.TALK, 8.0,
        ) { t ->
            FrameSpec(
                BodyPose(),
                audio = if (t >= 3.0 && t < 5.0) AudioObs(rmsDb = -2f, clippedFraction = 0.03f, labels = mapOf("Speech" to 0.8f)) else SPEECH,
            )
        },

        Scenario(
            "wind", "Outdoor travel shot; wind noise (classifier score 0.8) from 2.0 s.",
            Profile.TRAVEL, 7.0,
        ) { t ->
            FrameSpec(
                BodyPose(),
                audio = if (t >= 2.0) AudioObs(rmsDb = -18f, clippedFraction = 0f, labels = mapOf("Wind" to 0.8f)) else SPEECH,
            )
        },

        Scenario(
            "travel_keep_clear",
            "Travel shot: subject steps 1.2 m to the image right from 1.0 s, into the area a landmark should keep " +
                "(keep-clear region \"landmark\": x 0.75–0.98, y 0.30–0.90), and stays there.",
            Profile.TRAVEL, 6.0, keepClear = mapOf("landmark" to NormRect(0.75f, 0.30f, 0.98f, 0.90f)),
        ) { t -> FrameSpec(BodyPose(rootX = 1.2 * ramp(t, 1.0, 3.0))) },
    )


    fun byName(name: String): Scenario? = all.firstOrNull { it.name == name }
}
