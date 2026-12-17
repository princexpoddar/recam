package com.rehearsecam.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import com.rehearsecam.contracts.NormRect
import kotlin.math.abs

@Composable
internal fun KeepClearOverlay(session: SessionController, mirrored: Boolean) {
    val label = session.regionToMark
    var first by remember(label,mirrored) { mutableStateOf<Offset?>(null) }
    fun x(value: Float) = if (mirrored) 1f-value else value
    val taps = if (label == null && session.spec.tracksObject) Modifier.pointerInput(mirrored) {
        detectTapGestures { pixel ->
            val cx = x(pixel.x/size.width)
            val cy = pixel.y/size.height
            val left = (cx-.14f).coerceIn(0f,.72f)
            val top = (cy-.14f).coerceIn(0f,.72f)
            session.askForRegion("product")
            session.markRegion(NormRect(left,top,left+.28f,top+.28f))
        }
    } else if (label == null) Modifier else Modifier.testTag("mark-region").pointerInput(label,mirrored) {
        detectTapGestures { pixel ->
            val point=Offset(x((pixel.x/size.width).coerceIn(0f,1f)),(pixel.y/size.height).coerceIn(0f,1f))
            val start=first
            if (start == null) first=point
            else if (abs(point.x-start.x) >= .02f && abs(point.y-start.y) >= .02f) {
                session.markRegion(NormRect(minOf(start.x,point.x),minOf(start.y,point.y),maxOf(start.x,point.x),maxOf(start.y,point.y)))
                first=null
            }
        }
    }
    Canvas(Modifier.fillMaxSize().then(taps)) {
        val colour=Color(0xFFFFC857)
        session.spec.keepClear.values.forEach { b ->
            val left=minOf(x(b.x0),x(b.x1))
            drawRect(colour,Offset(left*size.width,b.y0*size.height),Size((b.x1-b.x0)*size.width,(b.y1-b.y0)*size.height),style=Stroke(3f))
        }
        first?.let { drawCircle(colour,7f,Offset(x(it.x)*size.width,it.y*size.height)) }
    }
}
