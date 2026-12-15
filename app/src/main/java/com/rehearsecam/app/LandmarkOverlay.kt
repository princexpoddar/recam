package com.rehearsecam.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.rehearsecam.contracts.*

private val bones = listOf(11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16, 11 to 23,
    12 to 24, 23 to 24, 23 to 25, 25 to 27, 27 to 31, 24 to 26, 26 to 28, 28 to 32)

/** SABER's dark-mode amber; the overlay sits on the camera feed in both themes. */
private val amber = Color(0xFFFB923C)

@Composable
internal fun LandmarkOverlay(obs: FrameObs?, decision: FrameDecision?) {
    if (obs == null) return
    Canvas(Modifier.fillMaxSize()) {
        fun point(x: Float, y: Float) = Offset((if (obs.frontCamera) 1f-x else x)*size.width, y*size.height)
        fun outline(box: NormRect, color: Color) {
            val left = if (obs.frontCamera) box.x1 else box.x0
            drawRect(color,point(left,box.y0),Size((box.x1-box.x0)*size.width,(box.y1-box.y0)*size.height),style = Stroke(3f))
        }
        decision?.safeRegion?.let { outline(it,Color.White.copy(alpha = .55f)) }
        decision?.envelope?.let { outline(it,amber.copy(alpha = .9f)) }
        obs.pose?.let { pose ->
            bones.forEach { (a,b) ->
                val start = pose.getOrNull(a); val end = pose.getOrNull(b)
                if (start != null && end != null && start.visibility >= .4f && end.visibility >= .4f)
                    drawLine(amber, point(start.x,start.y), point(end.x,end.y), 4f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        obs.hands.forEach { hand -> hand.landmarks.forEach { drawCircle(Color.White, 3f, point(it.x,it.y)) } }
        obs.face?.box?.let { box ->
            val left = if (obs.frontCamera) box.x1 else box.x0
            drawRect(Color.White.copy(alpha = .7f), point(left,box.y0), Size((box.x1-box.x0)*size.width,(box.y1-box.y0)*size.height),
                style = Stroke(2f))
        }
    }
}
