package com.rehearsecam.harness.eval

import com.rehearsecam.contracts.ContractJson
import com.rehearsecam.contracts.Lm
import com.rehearsecam.contracts.Profile
import com.rehearsecam.framing.Profiles
import com.rehearsecam.harness.synthetic.SyntheticTake
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Human (or ground-truth) labels for one recorded session (report §7.2): for each second of video, whether any
 * required body part was out of frame. Stored next to the session as `<name>.labels.json`.
 */
@Serializable
data class SessionLabels(
    val session: String,
    val profile: Profile,
    /** The evaluation condition the take was recorded under: B0, B1, A1, A2 or Full (Table 10). */
    val condition: String = "Full",
    val durationS: Int,
    /** Seconds s whose interval [s, s+1) had a required part out of frame. */
    val outOfFrameSeconds: List<Int>,
) {
    val compliant: Boolean get() = outOfFrameSeconds.isEmpty()

    companion object {
        fun fileFor(session: File) = File(session.parentFile, session.nameWithoutExtension + ".labels.json")

        fun read(file: File): SessionLabels = ContractJson.json.decodeFromString(serializer(), file.readText())

        fun write(file: File, labels: SessionLabels) = file.writeText(ContractJson.json.encodeToString(serializer(), labels))

        /** Labels a synthetic take from its noise-free truth, exactly as a careful labeller would. */
        fun fromTruth(take: SyntheticTake, profile: Profile, condition: String = "Full", fps: Double = 15.0): SessionLabels {
            val required = Profiles.of(profile).required
            val seconds = ((take.truth.size + fps - 1) / fps).toInt()
            val out = (0 until seconds).filter { s ->
                val from = (s * fps).toInt()
                val to = minOf(take.truth.size, ((s + 1) * fps).toInt())
                (from until to).any { i -> outOfFrame(take.truth[i], required) }
            }
            return SessionLabels(take.name, profile, condition, seconds, out)
        }

        fun outOfFrame(truth: List<Lm>?, required: Set<Int>): Boolean =
            truth == null || required.any { i -> truth[i].let { it.x !in 0f..1f || it.y !in 0f..1f } }
    }
}
