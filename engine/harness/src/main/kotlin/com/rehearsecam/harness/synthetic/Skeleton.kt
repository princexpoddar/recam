package com.rehearsecam.harness.synthetic

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 2D point in metres. X points to image right (the subject's left when facing the camera), Y points up. */
data class V(val x: Double, val y: Double) {
    operator fun plus(o: V) = V(x + o.x, y + o.y)
    operator fun minus(o: V) = V(x - o.x, y - o.y)
    operator fun times(k: Double) = V(x * k, y * k)
}

/** Unit vector for a limb at [deg] from hanging straight down, swung toward side [side] (+1 image right, -1 image left). */
private fun limbDir(deg: Double, side: Int): V {
    val r = deg * PI / 180.0
    return V(side * sin(r), -cos(r))
}

/** Perpendicular of [d], rotated 90° counter-clockwise. */
private fun perp(d: V) = V(-d.y, d.x)

/**
 * A pose of the stick figure. Arm angles: 0 = hanging down, 90 = horizontal to the side, 180 = straight up.
 * Elbow bend rotates the forearm further in the same direction as the arm angle.
 */
data class BodyPose(
    val leftArmDeg: Double = 10.0,
    val rightArmDeg: Double = 10.0,
    val leftElbowDeg: Double = 0.0,
    val rightElbowDeg: Double = 0.0,
    val legSpreadDeg: Double = 4.0,
    /** Lateral offset of the hip centre in metres (positive = image right). */
    val rootX: Double = 0.0,
    /** Vertical lift of the whole body in metres (jumps). */
    val rootLift: Double = 0.0,
    /**
     * Upper-body turn about the vertical axis in degrees (shoulders, arms and head; the hips stay square).
     * Positive brings the subject's left shoulder toward the camera.
     */
    val shoulderYawDeg: Double = 0.0,
    /** Head pitch about the neck in degrees; positive tucks the chin down. */
    val headPitchDeg: Double = 0.0,
)

/** Body proportions for a person of [heightM]; segment lengths scale with height. */
data class Body(val heightM: Double = 1.70) {
    private val k = heightM / 1.70
    val hipHalf = 0.14 * k
    val shoulderHalf = 0.20 * k
    val torso = 0.52 * k
    val neckToNose = 0.20 * k
    val upperArm = 0.30 * k
    val forearm = 0.27 * k
    val thigh = 0.45 * k
    val shin = 0.43 * k
    val scale = k
}

/** BlazePose landmark indices (33-point topology). "LEFT" means the subject's left. */
object Bp {
    const val NOSE = 0
    const val LEFT_EYE_INNER = 1; const val LEFT_EYE = 2; const val LEFT_EYE_OUTER = 3
    const val RIGHT_EYE_INNER = 4; const val RIGHT_EYE = 5; const val RIGHT_EYE_OUTER = 6
    const val LEFT_EAR = 7; const val RIGHT_EAR = 8
    const val MOUTH_LEFT = 9; const val MOUTH_RIGHT = 10
    const val LEFT_SHOULDER = 11; const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13; const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15; const val RIGHT_WRIST = 16
    const val LEFT_PINKY = 17; const val RIGHT_PINKY = 18
    const val LEFT_INDEX = 19; const val RIGHT_INDEX = 20
    const val LEFT_THUMB = 21; const val RIGHT_THUMB = 22
    const val LEFT_HIP = 23; const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25; const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27; const val RIGHT_ANKLE = 28
    const val LEFT_HEEL = 29; const val RIGHT_HEEL = 30
    const val LEFT_FOOT_INDEX = 31; const val RIGHT_FOOT_INDEX = 32
    const val COUNT = 33
}

/**
 * World-space joints of one frame, plus the 21-point hand skeletons (index 0 = subject's left hand).
 * [depth] is each body joint's distance in metres from the hip plane, negative toward the camera (MediaPipe's z).
 */
class Joints(val body: Array<V>, val hands: List<Array<V>>, val root: V, val depth: DoubleArray = DoubleArray(body.size))

/**
 * Computes all 33 BlazePose joints in metres for [pose]. The subject faces the camera, so the subject's
 * left side appears on the image right (positive X). The origin is the standing hip centre.
 */
fun worldJoints(b: Body, pose: BodyPose): Joints {
    val k = b.scale
    val j = Array(Bp.COUNT) { V(0.0, 0.0) }
    val root = V(pose.rootX, pose.rootLift)

    val nose = root + V(0.0, b.torso + b.neckToNose)
    j[Bp.NOSE] = nose
    for (side in intArrayOf(1, -1)) {
        val isLeft = side == 1
        fun s(x: Double) = x * side
        j[if (isLeft) Bp.LEFT_EYE_INNER else Bp.RIGHT_EYE_INNER] = nose + V(s(0.015 * k), 0.030 * k)
        j[if (isLeft) Bp.LEFT_EYE else Bp.RIGHT_EYE] = nose + V(s(0.032 * k), 0.035 * k)
        j[if (isLeft) Bp.LEFT_EYE_OUTER else Bp.RIGHT_EYE_OUTER] = nose + V(s(0.048 * k), 0.035 * k)
        j[if (isLeft) Bp.LEFT_EAR else Bp.RIGHT_EAR] = nose + V(s(0.075 * k), 0.015 * k)
        j[if (isLeft) Bp.MOUTH_LEFT else Bp.MOUTH_RIGHT] = nose + V(s(0.025 * k), -0.045 * k)
    }

    val hands = ArrayList<Array<V>>(2)
    for (side in intArrayOf(1, -1)) {
        val isLeft = side == 1
        val armDeg = if (isLeft) pose.leftArmDeg else pose.rightArmDeg
        val bendDeg = if (isLeft) pose.leftElbowDeg else pose.rightElbowDeg
        val shoulder = root + V(side * b.shoulderHalf, b.torso)
        val elbow = shoulder + limbDir(armDeg, side) * b.upperArm
        val foreDir = limbDir(armDeg + bendDeg, side)
        val wrist = elbow + foreDir * b.forearm
        val hand = handJoints(wrist, foreDir, side, k)

        j[if (isLeft) Bp.LEFT_SHOULDER else Bp.RIGHT_SHOULDER] = shoulder
        j[if (isLeft) Bp.LEFT_ELBOW else Bp.RIGHT_ELBOW] = elbow
        j[if (isLeft) Bp.LEFT_WRIST else Bp.RIGHT_WRIST] = wrist
        j[if (isLeft) Bp.LEFT_PINKY else Bp.RIGHT_PINKY] = hand[18]
        j[if (isLeft) Bp.LEFT_INDEX else Bp.RIGHT_INDEX] = hand[6]
        j[if (isLeft) Bp.LEFT_THUMB else Bp.RIGHT_THUMB] = hand[2]
        hands += hand

        val hip = root + V(side * b.hipHalf, 0.0)
        val legDir = limbDir(pose.legSpreadDeg, side)
        val knee = hip + legDir * b.thigh
        val ankle = knee + legDir * b.shin
        j[if (isLeft) Bp.LEFT_HIP else Bp.RIGHT_HIP] = hip
        j[if (isLeft) Bp.LEFT_KNEE else Bp.RIGHT_KNEE] = knee
        j[if (isLeft) Bp.LEFT_ANKLE else Bp.RIGHT_ANKLE] = ankle
        j[if (isLeft) Bp.LEFT_HEEL else Bp.RIGHT_HEEL] = ankle + V(0.0, -0.06 * k)
        j[if (isLeft) Bp.LEFT_FOOT_INDEX else Bp.RIGHT_FOOT_INDEX] = ankle + V(side * 0.06 * k, -0.07 * k)
    }
    val depth = DoubleArray(Bp.COUNT)
    if (pose.headPitchDeg != 0.0) {
        // Rotate the face (0–10) about the neck in the vertical plane: up' = up·cos φ − fwd·sin φ, fwd' = up·sin φ + fwd·cos φ.
        val phi = pose.headPitchDeg * PI / 180.0
        val neck = root + V(0.0, b.torso)
        for (i in 0..Bp.MOUTH_RIGHT) {
            val up = j[i].y - neck.y
            val fwd = -depth[i]
            j[i] = V(j[i].x, neck.y + up * cos(phi) - fwd * sin(phi))
            depth[i] = -(up * sin(phi) + fwd * cos(phi))
        }
    }
    if (pose.shoulderYawDeg != 0.0) {
        // Turn the upper body (0–22 and the hands) about the vertical axis through the hip centre.
        val psi = pose.shoulderYawDeg * PI / 180.0
        fun turn(p: V, d: Double): Pair<V, Double> {
            val dx = p.x - root.x
            val fwd = -d
            return V(root.x + dx * cos(psi) - fwd * sin(psi), p.y) to -(dx * sin(psi) + fwd * cos(psi))
        }
        for (i in 0..Bp.RIGHT_THUMB) {
            val (p, d) = turn(j[i], depth[i]); j[i] = p; depth[i] = d
        }
        for (h in hands) for (i in h.indices) h[i] = turn(h[i], 0.0).first
    }
    return Joints(j, hands, root, depth)
}

/** MediaPipe 21-point hand: 0 wrist, 1-4 thumb, 5-8 index, 9-12 middle, 13-16 ring, 17-20 pinky. */
private fun handJoints(wrist: V, dir: V, side: Int, k: Double): Array<V> {
    // "Across the palm" direction, pointing from the pinky side toward the thumb side.
    val across = perp(dir) * (-side.toDouble())
    val h = Array(21) { wrist }
    fun finger(base: Int, baseAlong: Double, offset: Double, lengths: DoubleArray) {
        var p = wrist + dir * (baseAlong * k) + across * (offset * k)
        h[base] = p
        for (i in lengths.indices) {
            p += dir * (lengths[i] * k)
            h[base + 1 + i] = p
        }
    }
    finger(1, 0.020, 0.025, doubleArrayOf(0.030, 0.025, 0.020))   // thumb
    finger(5, 0.090, 0.025, doubleArrayOf(0.040, 0.025, 0.020))   // index
    finger(9, 0.090, 0.005, doubleArrayOf(0.045, 0.028, 0.020))   // middle
    finger(13, 0.085, -0.015, doubleArrayOf(0.040, 0.025, 0.020)) // ring
    finger(17, 0.080, -0.033, doubleArrayOf(0.030, 0.020, 0.018)) // pinky
    return h
}
