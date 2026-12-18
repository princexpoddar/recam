package com.rehearsecam.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.perception.PoseGuide

/**
 * The pose to strike, drawn as a ghost outline over the feed on the person's hips and torso. It is dashed
 * and faint while the pose is off, and turns solid and brighter as the live pose matches it.
 */
@Composable
internal fun PoseOutline(id: String, obs: FrameObs?, controls: CameraControls) {
    val template = PoseGuide.byId(id) ?: return
    val score = controls.poseMatch?.score ?: 0
    val strength by animateFloatAsState((score / 100f).coerceIn(0f, 1f), label = "pose match")
    Canvas(Modifier.fillMaxSize()) {
        val aspect = size.width / size.height
        controls.poseAspect = aspect
        val front = obs?.frontCamera == true
        val placed = PoseGuide.place(template, obs?.pose, aspect)
        fun at(i: Int) = placed[i]?.let { (x, y) -> Offset((if (front) 1f - x else x) * size.width, y * size.height) }
        val matched = score >= 82
        val colour = Color.White.copy(alpha = .35f + .55f * strength)
        val width = 6.dp.toPx()
        val dash = if (matched) null else PathEffect.dashPathEffect(floatArrayOf(18f, 12f))
        (PoseGuide.torso + PoseGuide.limbs).forEach { (a, b) ->
            val p = at(a); val q = at(b)
            if (p != null && q != null) drawLine(colour, p, q, width, StrokeCap.Round, dash)
        }
        // Head: a circle above the shoulders, sized from the shoulder width.
        val nose = at(PoseGuide.NOSE)
        val l = at(PoseGuide.L_SHOULDER); val r = at(PoseGuide.R_SHOULDER)
        if (nose != null && l != null && r != null) {
            val radius = (l - r).getDistance() * .32f
            drawCircle(colour, radius, nose, style = androidx.compose.ui.graphics.drawscope.Stroke(width, pathEffect = dash))
        }
        listOf(PoseGuide.L_WRIST, PoseGuide.R_WRIST, PoseGuide.L_ANKLE, PoseGuide.R_ANKLE).forEach { i ->
            at(i)?.let { drawCircle(colour, width * .9f, it) }
        }
    }
}
