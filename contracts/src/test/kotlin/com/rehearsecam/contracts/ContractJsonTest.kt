package com.rehearsecam.contracts

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals

class ContractJsonTest {
    private fun frame(t: Long) = FrameObs(
        tNanos = t,
        zoomRatio = 1f,
        frontCamera = false,
        pose = List(33) { Lm(0.5f, 0.5f, visibility = 0.9f) },
        poseWorld = List(33) { Lm(0f, 0f, 0f) },
        hands = listOf(HandObs(List(21) { Lm(0.4f, 0.4f) }, isLeft = true, gesture = Gesture.OPEN_PALM, gestureScore = 0.8f)),
        face = FaceObs(NormRect(0.4f, 0.1f, 0.6f, 0.3f), leftEyeOpen = 0.9f),
        luma = LumaStats(0.5f, 0.5f, 0.4f, 0.5f, 0.5f, 0.01f, 0.02f),
        chroma = ChromaStats(null, null),
        sharpness = 120f,
        imu = ImuObs(0.5f, -1f, 0.01f, shock = false),
        audio = null,
    )

    @Test
    fun frameObsJsonLinesRoundTrip() {
        val frames = listOf(frame(1), frame(2), frame(3))
        assertEquals(frames, ContractJson.decodeLines(ContractJson.encodeLines(frames)))
    }

    @Test
    fun sealedTypesRoundTrip() {
        val decision = FrameDecision(
            findings = listOf(Finding("LIMB_OUT", Priority.GUIDANCE, mapOf("part" to "left_wrist"))),
            utterances = listOf(Utterance("Your left hand leaves the frame.", Priority.GUIDANCE, "LIMB_OUT")),
            camera = listOf(CameraCommand.SetZoom(0.8f), CameraCommand.SetMode(CaptureMode.HDR)),
            fireShutter = false,
            envelope = NormRect(0.1f, 0.1f, 0.9f, 0.9f),
            safeRegion = NormRect(0.08f, 0.06f, 0.92f, 0.94f),
        )
        val json = ContractJson.json
        assertEquals(decision, json.decodeFromString<FrameDecision>(json.encodeToString(decision)))

        val commands: List<Command> = listOf(Command.Start, Command.Photos(5), Command.Wider)
        assertEquals(commands, json.decodeFromString<List<Command>>(json.encodeToString(commands)))
    }
}
