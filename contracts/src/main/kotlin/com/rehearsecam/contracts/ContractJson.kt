package com.rehearsecam.contracts

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The single JSON configuration both tracks must use, so session logs written on the phone (Track A)
 * replay byte-compatibly in the harness (Track B). FrameObs logs are JSON Lines: one FrameObs per line.
 */
object ContractJson {
    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = true
        classDiscriminator = "type"
    }

    fun encodeFrame(obs: FrameObs): String = json.encodeToString(obs)

    fun decodeFrame(line: String): FrameObs = json.decodeFromString(line)

    fun encodeLines(frames: List<FrameObs>): String = frames.joinToString("\n") { encodeFrame(it) }

    fun decodeLines(text: String): List<FrameObs> =
        text.lineSequence().filter { it.isNotBlank() }.map { decodeFrame(it) }.toList()
}
