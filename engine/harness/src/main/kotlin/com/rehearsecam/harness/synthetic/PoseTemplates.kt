package com.rehearsecam.harness.synthetic

import com.rehearsecam.contracts.ContractJson
import com.rehearsecam.contracts.Lm
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/**
 * The pose template library (report §5.7) as normalised 3D world landmarks, generated from the synthetic skeleton
 * and committed as a resource of `:engine:compose` (which cannot depend on the harness). Regenerate with
 * `./gradlew :engine:harness:run --args="templates"`; a harness test fails if the resource drifts.
 */
object PoseTemplates {
    val poses: Map<String, BodyPose> = linkedMapOf(
        "front_relaxed" to BodyPose(),
        "three_quarter" to BodyPose(shoulderYawDeg = 30.0),
        "arms_up" to BodyPose(leftArmDeg = 150.0, rightArmDeg = 150.0),
        "hand_on_hip" to BodyPose(leftArmDeg = 35.0, leftElbowDeg = -110.0),
    )

    /** Resource path inside `:engine:compose`, relative to the engine folder. */
    const val RESOURCE = "compose/src/main/resources/com/rehearsecam/compose/pose_templates.json"

    fun world(pose: BodyPose, body: Body = Body()): List<Lm> {
        val j = worldJoints(body, pose)
        return j.body.mapIndexed { i, p -> Lm(r(p.x - j.root.x), r(-(p.y - j.root.y)), r(j.depth[i]), 1f) }
    }

    fun json(): String {
        val ser = MapSerializer(String.serializer(), ListSerializer(Lm.serializer()))
        return ContractJson.json.encodeToString(ser, poses.mapValues { world(it.value) }) + "\n"
    }

    fun write(engineDir: File): File = File(engineDir, RESOURCE).also { it.parentFile.mkdirs(); it.writeText(json()) }

    private fun r(v: Double) = Math.round(v * 10000) / 10000f
}
