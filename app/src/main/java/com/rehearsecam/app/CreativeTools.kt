package com.rehearsecam.app

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.rehearsecam.app.ui.*
import com.rehearsecam.camera.DeviceCamera
import com.rehearsecam.contracts.*
import com.rehearsecam.perception.*
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun StudioTools(session: SessionController, controls: CameraControls, device: DeviceCamera) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                session.referenceRegion = null
                session.reference = withContext(Dispatchers.Default) { readReference(context, uri) }
                message = "Guide ready. Line up the live image with the overlay."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Could not read this reference. Try another photo or clip." }
            finally { busy = false }
        }
    }
    SectionHeader("Studio tools", "Before the take")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Preview both formats", Modifier.weight(1f))
        BrandSwitch(session.dualPreview) { session.dualPreview = it; session.moveCheck = ""; session.checkingMovement = false }
    }
    Caption(if (session.spec.isPhoto) "See the landscape and vertical crops before shooting."
        else "Save both landscape and vertical videos automatically after the take.")
    if (session.dualPreview) OutlineButton("Check my widest move", {
        session.moveCheck = ""
        session.checkingMovement = true
        controls.sheet = null
    })
    OutlineButton(if (session.reference == null) "Choose a reference" else "Replace reference", {
        pick.launch(arrayOf("image/*", "video/*"))
    }, enabled = !busy)
    Caption("Trace a photo or rehearse the first 12 seconds of a clip. The guide stays off saved footage.")
    val reference = session.reference
    if (reference != null) {
        val sample = reference.frames.first()
        var marking by remember(reference) { mutableStateOf(false) }
        var first by remember(reference, marking) { mutableStateOf<Offset?>(null) }
        Box(Modifier.fillMaxWidth().height(144.dp), contentAlignment = Alignment.Center) {
            val overlay = if (!marking) Modifier else Modifier.pointerInput(reference) {
                detectTapGestures { point ->
                    val p = Offset((point.x/size.width).coerceIn(0f,1f), (point.y/size.height).coerceIn(0f,1f))
                    val start = first
                    if (start == null) first = p
                    else if (abs(p.x-start.x) > .025f && abs(p.y-start.y) > .025f) {
                        val region = NormRect(minOf(start.x,p.x), minOf(start.y,p.y), maxOf(start.x,p.x), maxOf(start.y,p.y))
                        scope.launch {
                            busy = true
                            try { session.reference = withContext(Dispatchers.Default) { reference.trackRegion(region) } }
                            finally { busy = false }
                        }
                    }
                }
            }
            Box(Modifier.aspectRatio(sample.image.width.toFloat()/sample.image.height).then(overlay)) {
                Image(sample.image.asImageBitmap(), "Shot reference", Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    first?.let { drawCircle(Color.White, 5f, Offset(it.x*size.width, it.y*size.height)) }
                    sample.subject?.let { box -> drawRect(Color.White, Offset(box.x0*size.width, box.y0*size.height),
                        androidx.compose.ui.geometry.Size((box.x1-box.x0)*size.width, (box.y1-box.y0)*size.height),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(3f)) }
                }
            }
        }
        if (marking) Caption("Tap two opposite corners of the subject in the reference.")
        GhostButton("Mark reference subject", { marking = !marking; first = null })
        if (sample.subject != null) OutlineButton("Mark same subject in camera", {
            controls.sheet = null
            session.askForRegion(if (session.spec.tracksObject) "product" else if (session.profile == Profile.COOKING) "table detail" else "reference subject")
        })
        if (sample.pose != null || sample.subject != null) OutlineButton("Match reference zoom", {
            val live = if (sample.subject != null) session.latest?.objectBox else session.latest?.pose?.let(CreativeCuts::bounds)
            val goal = sample.subject ?: CreativeCuts.bounds(sample.pose.orEmpty())
            val previewAspect = controls.poseAspect
            val target = goal?.let { fitReference(it, sample.image.width.toFloat()/sample.image.height, previewAspect) }
            if (live == null || target == null || live.y1-live.y0 < .08f) {
                message = "Step into view so Solake can measure your framing."
            } else scope.launch {
                busy = true
                try {
                    val zoom = (device.zoom * (target.y1-target.y0)/(live.y1-live.y0))
                        .coerceIn(device.profile.zoomMin,device.profile.zoomMax)
                    device.execute(CameraCommand.SetZoom(zoom))
                    session.changeSpec(session.spec.copy(lockZoom = true))
                    message = "Zoom matched within this lens's range."
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { message = "This lens could not change zoom." }
                finally { busy = false }
            }
        }, enabled = !busy && controls.ready)
        GhostButton("Remove reference", { session.reference = null; session.referenceRegion = null; message = "" })
    }
    if (session.profile == Profile.COOKING) OutlineButton("Mark ingredient or dish", {
        controls.sheet = null
        session.askForRegion("table detail")
    })
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Caption(message)
    PrimaryButton("Back to camera", { controls.sheet = null }, enabled = !busy)
}

internal fun fitReference(box: NormRect, referenceAspect: Float, previewAspect: Float): NormRect {
    val width = minOf(1f, referenceAspect / previewAspect)
    val height = minOf(1f, previewAspect / referenceAspect)
    fun x(v: Float) = (1-width)/2 + v*width
    fun y(v: Float) = (1-height)/2 + v*height
    return NormRect(x(box.x0), y(box.y0), x(box.x1), y(box.y1))
}

@Composable
internal fun StudioOverlay(session: SessionController, perception: FramePerception, frame: FrameObs?) {
    val reference = session.reference
    val dual = session.showFormatPreviews
    if (reference == null && !dual) return
    val observed = frame?.let { CreativeCuts.subject(it, session.spec.tracksObject) } ?: session.decision?.envelope
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val aspect = maxWidth.value / maxHeight.value
        val image by perception.studioImage.collectAsState()
        var tip = ""
        if (reference != null) {
            var index by remember(reference) { mutableIntStateOf(0) }
            LaunchedEffect(reference) {
                while (reference.frames.size > 1) {
                    val next = (index + 1) % reference.frames.size
                    val end = if (next == 0) reference.durationMs else reference.frames[next].atMs
                    delay((end-reference.frames[index].atMs).coerceAtLeast(60))
                    index = next
                }
            }
            val sample = reference.frames[index]
            Image(sample.image.asImageBitmap(), "Reference overlay", Modifier.fillMaxSize(), alpha = .30f, contentScale = ContentScale.Fit)
            val target = (sample.subject ?: sample.pose?.let(CreativeCuts::bounds))?.let {
                fitReference(it, sample.image.width.toFloat()/sample.image.height, aspect)
            }
            val live = if (sample.subject != null) frame?.objectBox else frame?.pose?.let(CreativeCuts::bounds)
            val angle = remember(image) { image?.let(::strongLineAngle) }
            val rollDifference = sample.angle?.let { goal -> angle?.let { abs(goal - if (frame?.frontCamera == true) -it else it) } }
            if (target != null && live != null) {
                val cx = (live.x0 + live.x1)/2
                val dx = (target.x0 + target.x1)/2 - if (frame?.frontCamera == true) 1-cx else cx
                val dy = (target.y0 + target.y1-live.y0-live.y1)/2
                val dh = target.y1-target.y0 - (live.y1-live.y0)
                tip = when {
                    abs(dh) > .12f -> if (dh > 0) "Move closer" else "Step back"
                    abs(dx) > .08f -> if (dx > 0) "Move right on screen" else "Move left on screen"
                    abs(dy) > .08f -> if (dy > 0) "Frame yourself lower" else "Frame yourself higher"
                    rollDifference != null && rollDifference in 8f..82f -> "Match the tilt of the guide lines"
                    else -> "Reference framing matched"
                }
            } else tip = if (rollDifference != null && rollDifference in 8f..82f) "Match the tilt of the guide lines" else "Line up with the reference"
        }
        val bothFit = observed?.let { box ->
            listOf(16f/9, 9f/16).all { CreativeCuts.fits(box, CreativeCuts.crop(box, it, aspect, false)) }
        }
        val latestFit by rememberUpdatedState(bothFit)
        val latestTime by rememberUpdatedState(frame?.tNanos)
        LaunchedEffect(session.checkingMovement, dual) {
            if (!dual || !session.checkingMovement) return@LaunchedEffect
            var fits = 0
            var misses = 0
            var last: Long? = null
            try {
                repeat(20) {
                    delay(250)
                    if (latestTime != last) {
                        when (latestFit) { true -> fits++; false -> misses++; null -> Unit }
                        last = latestTime
                    }
                }
                session.moveCheck = when {
                    misses > 0 -> "Move back. Part of the movement leaves a crop."
                    fits < 10 -> "Too few tracked frames. Repeat in better light."
                    else -> "Tracked movement fits both formats."
                }
            } finally { session.checkingMovement = false }
        }
        Column(Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(alpha = .68f)).padding(4.dp)) {
            if (dual) {
                val bitmap = image
                if (bitmap != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((ratio, label) in listOf(16f/9 to "16:9", 9f/16 to "9:16")) {
                        val centre = CreativeCuts.crop(null, ratio, bitmap.width.toFloat()/bitmap.height, false)
                        val key = frame?.let { CreativeCuts.subjectCrop(it, centre, session.spec.tracksObject) } ?: centre
                        CropPreview(bitmap, key, ratio, label, frame?.frontCamera == true)
                    }
                }
                Text(when {
                    session.checkingMovement -> "Do your widest move · 5 s"
                    session.moveCheck.isNotBlank() -> session.moveCheck
                    bothFit == false -> "Step back to fit both crops"
                    bothFit == true -> "Subject fits both"
                    else -> "Waiting for subject"
                }, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            if (tip.isNotBlank()) Text(tip, color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CropPreview(bitmap: Bitmap, key: CropKey, ratio: Float, label: String, mirror: Boolean) {
    Box {
        Canvas(Modifier.height(62.dp).aspectRatio(ratio).graphicsLayer { scaleX = if (mirror) -1f else 1f }) {
            val width = (bitmap.width * key.w).roundToInt().coerceIn(1, bitmap.width)
            val height = (bitmap.height * key.h).roundToInt().coerceIn(1, bitmap.height)
            drawImage(bitmap.asImageBitmap(),
                srcOffset = IntOffset(((key.cx-key.w/2)*bitmap.width).roundToInt().coerceIn(0, bitmap.width-width),
                    ((key.cy-key.h/2)*bitmap.height).roundToInt().coerceIn(0, bitmap.height-height)),
                srcSize = IntSize(width, height), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        }
        Text(label, Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha=.65f)),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
