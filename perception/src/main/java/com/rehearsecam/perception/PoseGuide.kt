package com.rehearsecam.perception

import com.rehearsecam.contracts.Lm
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * A pose to strike, as BlazePose joints in body units: the origin is between the hips, one unit is the
 * torso (hip centre to shoulder centre), x grows to the image right and y grows down. Joints are in camera
 * image coordinates, so the subject's left side (odd indices) sits at positive x when they face the camera.
 */
class PoseTemplate(val id: String, val name: String, val joints: Map<Int, Pair<Float, Float>>)

/** How close a live pose is to a template, and the one change that would help most. */
data class PoseMatch(val score: Int, val tip: String?)

object PoseGuide {
    const val NOSE = 0
    const val L_SHOULDER = 11; const val R_SHOULDER = 12
    const val L_ELBOW = 13; const val R_ELBOW = 14
    const val L_WRIST = 15; const val R_WRIST = 16
    const val L_HIP = 23; const val R_HIP = 24
    const val L_KNEE = 25; const val R_KNEE = 26
    const val L_ANKLE = 27; const val R_ANKLE = 28

    /** The limbs drawn and scored: upper arms, forearms, thighs, shins. */
    val limbs = listOf(
        L_SHOULDER to L_ELBOW, L_ELBOW to L_WRIST, R_SHOULDER to R_ELBOW, R_ELBOW to R_WRIST,
        L_HIP to L_KNEE, L_KNEE to L_ANKLE, R_HIP to R_KNEE, R_KNEE to R_ANKLE,
    )
    /** The frame of the body: shoulders, hips and the sides joining them. */
    val torso = listOf(L_SHOULDER to R_SHOULDER, L_HIP to R_HIP, L_SHOULDER to L_HIP, R_SHOULDER to R_HIP)

    private fun body(arms: Map<Int, Pair<Float, Float>>, legs: Map<Int, Pair<Float, Float>> = STANDING) = mapOf(
        NOSE to (0f to -1.38f),
        L_SHOULDER to (.4f to -1f), R_SHOULDER to (-.4f to -1f),
        L_HIP to (.24f to 0f), R_HIP to (-.24f to 0f),
    ) + arms + legs

    private val STANDING = mapOf(L_KNEE to (.28f to .82f), L_ANKLE to (.3f to 1.64f), R_KNEE to (-.28f to .82f), R_ANKLE to (-.3f to 1.64f))
    private val ARMS_DOWN = mapOf(L_ELBOW to (.5f to -.46f), L_WRIST to (.54f to .06f), R_ELBOW to (-.5f to -.46f), R_WRIST to (-.54f to .06f))

    val all = listOf(
        PoseTemplate("hips", "Hands on hips", body(mapOf(
            L_ELBOW to (.86f to -.56f), L_WRIST to (.34f to -.1f), R_ELBOW to (-.86f to -.56f), R_WRIST to (-.34f to -.1f)))),
        PoseTemplate("wave", "Wave hello", body(mapOf(
            L_ELBOW to (.5f to -.46f), L_WRIST to (.54f to .06f), R_ELBOW to (-.9f to -1.18f), R_WRIST to (-.96f to -1.72f)))),
        PoseTemplate("open", "Arms open", body(mapOf(
            L_ELBOW to (.92f to -1.18f), L_WRIST to (1.38f to -1.42f), R_ELBOW to (-.92f to -1.18f), R_WRIST to (-1.38f to -1.42f)))),
        PoseTemplate("victory", "Victory", body(mapOf(
            L_ELBOW to (.62f to -1.48f), L_WRIST to (.82f to -2f), R_ELBOW to (-.62f to -1.48f), R_WRIST to (-.82f to -2f)))),
        PoseTemplate("crossed", "Arms crossed", body(mapOf(
            L_ELBOW to (.56f to -.5f), L_WRIST to (-.22f to -.6f), R_ELBOW to (-.56f to -.5f), R_WRIST to (.22f to -.66f)))),
        PoseTemplate("lean", "Relaxed lean", body(ARMS_DOWN, mapOf(
            L_KNEE to (.3f to .82f), L_ANKLE to (.34f to 1.64f), R_KNEE to (-.1f to .76f), R_ANKLE to (-.34f to 1.56f)))),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }

    private fun visible(l: Lm?) = l != null && l.visibility >= .5f

    /**
     * Where to draw [template] in normalised image coordinates: on the person's hips and torso when [pose] is
     * seen, otherwise standing in the middle of the frame. [aspect] is the displayed width over height.
     */
    fun place(template: PoseTemplate, pose: List<Lm>?, aspect: Float): Map<Int, Pair<Float, Float>> {
        var cx = .5f; var cy = .5f; var unit = .17f
        if (pose != null && pose.size > R_ANKLE && listOf(L_SHOULDER, R_SHOULDER, L_HIP, R_HIP).all { visible(pose[it]) }) {
            cx = (pose[L_HIP].x + pose[R_HIP].x) / 2; cy = (pose[L_HIP].y + pose[R_HIP].y) / 2
            val sx = (pose[L_SHOULDER].x + pose[R_SHOULDER].x) / 2; val sy = (pose[L_SHOULDER].y + pose[R_SHOULDER].y) / 2
            unit = hypot((sx - cx) * aspect, sy - cy).coerceAtLeast(.05f)
        }
        return template.joints.mapValues { (_, p) -> (cx + p.first * unit / aspect) to (cy + p.second * unit) }
    }

    private fun angle(ax: Float, ay: Float, bx: Float, by: Float) = Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble()))

    private fun diff(a: Double, b: Double): Double { val d = abs(a - b) % 360; return if (d > 180) 360 - d else d }

    /**
     * Scores [pose] against [template] by limb direction, 0 to 100, over the limbs both show. Needs both arms;
     * legs count when seen. Null when the arms aren't visible enough to judge.
     */
    fun match(template: PoseTemplate, pose: List<Lm>?, aspect: Float): PoseMatch? {
        if (pose == null || pose.size <= R_ANKLE) return null
        val scored = limbs.mapNotNull { (a, b) ->
            if (!visible(pose[a]) || !visible(pose[b])) return@mapNotNull null
            val ta = template.joints[a] ?: return@mapNotNull null
            val tb = template.joints[b] ?: return@mapNotNull null
            val live = angle(pose[a].x * aspect, pose[a].y, pose[b].x * aspect, pose[b].y)
            val target = angle(ta.first, ta.second, tb.first, tb.second)
            Triple(a to b, diff(live, target), target)
        }
        if (scored.count { it.first.first in ARM_JOINTS } < 4) return null
        val score = scored.map { (1 - it.second / 70.0).coerceIn(0.0, 1.0) }.average()
        val worst = scored.maxBy { it.second }
        val tip = if (worst.second < 25) null else tip(worst.first, pose, template, aspect)
        return PoseMatch((score * 100).toInt(), tip)
    }

    private val ARM_JOINTS = setOf(L_SHOULDER, L_ELBOW, R_SHOULDER, R_ELBOW)

    /** One short spoken nudge for the limb furthest off, named from the person's own side. */
    private fun tip(limb: Pair<Int, Int>, pose: List<Lm>, template: PoseTemplate, aspect: Float): String {
        val (a, b) = limb
        val side = if (a % 2 == 1) "left" else "right"
        val part = when (b) { L_ELBOW, R_ELBOW -> "$side arm"; L_WRIST, R_WRIST -> "$side hand"; L_KNEE, R_KNEE -> "$side knee"; else -> "$side foot" }
        val placed = place(template, pose, aspect)
        val target = placed[b] ?: return "Match the outline."
        val dy = target.second - pose[b].y
        val dx = (target.first - pose[b].x) * aspect
        return if (abs(dy) >= abs(dx)) (if (dy < 0) "Raise your $part a little." else "Lower your $part a little.")
        else {
            // Image x grows toward the person's left when they face the camera.
            val towardTheirLeft = dx > 0
            "Move your $part a little to your ${if (towardTheirLeft) "left" else "right"}."
        }
    }
}
