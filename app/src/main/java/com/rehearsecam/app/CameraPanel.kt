package com.rehearsecam.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rehearsecam.app.ui.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehearsecam.camera.DeviceCamera
import com.rehearsecam.contracts.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class CameraControls(private val scope: kotlinx.coroutines.CoroutineScope) {
    var keyframe: (() -> ByteArray?)? = null
    var say: ((Utterance) -> Unit)? = null
    var camera by mutableStateOf<DeviceCamera?>(null)
    val ready get() = camera != null
    var busy by mutableStateOf(false)
    var preflightOk by mutableStateOf(false)
    var message by mutableStateOf("")
    var listening by mutableStateOf(false)
    var handsFree by mutableStateOf(false)
    var preparingVoice by mutableStateOf(false)
    @Volatile var voiceMeter: com.rehearsecam.perception.SoundMeter? = null
    var countdown by mutableStateOf(0)
    private var countdownJob: kotlinx.coroutines.Job? = null
    fun cancelCountdown() { countdownJob?.cancel(); countdown = 0 }
    fun start(session: SessionController) {
        val device = camera ?: return
        busy = true
        countdownJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            try {
                for (number in 3 downTo 1) { countdown = number; kotlinx.coroutines.delay(1000) }
                countdown = 0
                if (camera !== device || session.state != SessionState.ARMED) { busy = false; return@launch }
                device.start(onStarted = {
                    session.startTake(device.supervisesVideo)
                    android.util.Log.i("SolakeMetrics","setup_ms=${session.setupMs}")
                    busy = false
                }, onProgress = session::videoProgress, onFinish = { uri, error ->
                busy = false

                message = error ?: "Take saved"
                if (session.state == SessionState.CAPTURE) {
                    if (uri != null && error == null) session.recorded(uri,device.applicationContext)
                    else session.failedRecording(error ?: "No video saved. Start a new take.")
                }
            })
            } catch (e: CancellationException) { busy = false; throw e }
            catch (e: Exception) { busy = false; message = e.message ?: "Cannot record" }
        }
    }
    fun stop() { busy = true; camera?.stop() }
}

@Composable
internal fun rememberCameraControls(active: Boolean, session: SessionController): CameraControls {
    val scope = rememberCoroutineScope()
    val controls = remember(scope) { CameraControls(scope) }
    DisposableEffect(active) {
        onDispose {
            controls.cancelCountdown()
            controls.camera?.close()
            controls.camera = null
            controls.busy = false
            // CameraX finalization owns the CAPTURE transition, including during Activity recreation.
        }
    }
    return controls
}

@Composable
internal fun CameraPanel(controls: CameraControls, session: SessionController, actions: @Composable () -> Unit = {}) {
    val stage = session.state
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val view = remember(context) { PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FIT_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    } }
    var permitted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,
        Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = it[Manifest.permission.CAMERA] == true
    }
    if (!permitted) {
        GlassCard {
            IconTile(androidx.compose.material.icons.Icons.Outlined.Videocam)
            Text("Camera access", style = MaterialTheme.typography.titleMedium, color = Tokens.fg)
            Lede("Solake watches the preview on this phone to frame and guide the shot. Nothing leaves the device.")
            PrimaryButton("Allow camera and microphone",
                { request.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) })
        }
        return
    }
    var debug by remember { mutableStateOf(false) }
    val thermal = thermalPolicy(context,debug)
    val perception = remember(owner, view) { com.rehearsecam.perception.FramePerception(context.applicationContext) }
    val resumed = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
    val meterActive = resumed == androidx.lifecycle.Lifecycle.State.RESUMED &&
        thermal == com.rehearsecam.perception.ThermalPolicy.FULL && stage in listOf(SessionState.PREFLIGHT,SessionState.SETUP,SessionState.REHEARSAL) &&
        ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val useVoiceAudio = controls.handsFree || controls.listening
    DisposableEffect(meterActive, useVoiceAudio, perception) {
        val meter = if (meterActive) com.rehearsecam.perception.SoundMeter(context.applicationContext) else null
        perception.audio = meter
        if (useVoiceAudio) {
            meter?.startFromVoice()
            controls.voiceMeter = meter
        } else meter?.start()
        onDispose { controls.voiceMeter = null; perception.audio = null; meter?.close() }
    }
    SideEffect { perception.thermal = thermal; session.pressure(thermal.maxHz == 0) }
    SideEffect {
        perception.state = stage
        perception.profile = session.profile
        perception.preparingVoice = controls.preparingVoice
    }
    var observation by remember { mutableStateOf<FrameObs?>(null) }
    val voice = remember(context) { com.rehearsecam.voice.VoiceOutput(context) { controls.camera?.torch(it) } }
    LaunchedEffect(voice,session.language) { voice.language(session.language) }
    DisposableEffect(voice,view) {
        controls.say = { if (session.profile != Profile.SIGN) voice.speak(it) }
        controls.keyframe = {
            view.bitmap?.let { raw ->
                val width = minOf(384,raw.width)
                val scaled = android.graphics.Bitmap.createScaledBitmap(raw,width,(raw.height*width/raw.width).coerceAtLeast(1),true)
                val front = observation?.frontCamera == true
                val bitmap = if (front) android.graphics.Bitmap.createBitmap(scaled,0,0,scaled.width,scaled.height,
                    android.graphics.Matrix().apply { setScale(-1f,1f) },true) else scaled
                try {
                    java.io.ByteArrayOutputStream().use { out ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,80,out)
                        out.toByteArray()
                    }
                } finally { if (bitmap !== scaled) bitmap.recycle(); if (scaled !== raw) scaled.recycle(); raw.recycle() }
            }
        }
        onDispose { controls.keyframe = null; controls.say = null; voice.close() }
    }
    LaunchedEffect(stage) { if (stage == SessionState.CAPTURE) voice.quiet() }
    val preflight = remember(perception) { PreflightWindow() }
    LaunchedEffect(session.plan) {
        if (session.state == SessionState.REHEARSAL) session.plan?.let { plan ->
            try { for (command in plan.camera) controls.camera?.execute(command) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { controls.message = e.message ?: "Framing adjustment failed" }
            controls.message = plan.utterances.joinToString(" ") { it.text }
            if (session.profile != Profile.SIGN) plan.utterances.forEach(voice::speak)
        }
    }
    val commands = remember { kotlinx.coroutines.channels.Channel<CameraCommand>(32) }
    LaunchedEffect(commands) {
        for (command in commands) {
            try { controls.camera?.execute(command) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { controls.message = e.message ?: "Camera adjustment failed" }
        }
    }
    val hold = remember(perception) { com.rehearsecam.voice.GestureHold() }
    var observationHz by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(perception, voice) {
        var firstNs = 0L
        var intervals = 0
        perception.frames.collect { frame ->
            if (firstNs == 0L) firstNs = frame.tNanos else intervals++
            val span = frame.tNanos-firstNs
            if (span >= 2_000_000_000L) {
                observationHz = intervals*1_000_000_000f/span
                android.util.Log.i("SolakeMetrics","stage=${session.state} observations_hz=$observationHz thermal=${perception.thermal}")
                firstNs = frame.tNanos
                intervals = 0
            }
            if (session.state == SessionState.PREFLIGHT) preflight.update(frame,perception.contrast,session.spec.levelMode)
            observation = frame
            session.observe(frame)
            val quietTake = session.state == SessionState.CAPTURE && session.spec.silentDuringTake
            val visual = session.profile == Profile.SIGN
            val decision = session.decision
            decision?.camera?.forEach { commands.trySend(it) }
            when (hold.update(frame.hands, frame.tNanos)) {
                Gesture.THUMB_UP -> if (session.state == SessionState.SETUP && !controls.busy) session.advance()
                    else dispatch(Command.Start,session,controls,scope)
                Gesture.OPEN_PALM -> dispatch(Command.Stop,session,controls,scope)
                Gesture.VICTORY -> dispatch(Command.Photos(1),session,controls,scope)
                Gesture.CLOSED_FIST -> if (session.state != SessionState.CAPTURE && !controls.busy) session.finish()
                else -> Unit
            }
            if (decision?.fireShutter == true) dispatch(Command.Photos(6),session,controls,scope)
            if (!quietTake && !visual) decision?.utterances?.filter {
                !perception.thermal.poseOnly || it.priority == Priority.CRITICAL
            }?.forEach(voice::speak)
            decision?.findings?.firstOrNull { it.params["onset"] == "true" && it.severity != Priority.INFO }?.let {
                if (!quietTake) voice.cue(it.severity == Priority.CRITICAL, visual, !visual)
            }
        }
    }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val portrait = configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val fill = observation?.let { it.frontCamera && (it.luma.face ?: it.luma.global) < .42f } == true
    val sign = session.profile == Profile.SIGN
    val arrow = if (!sign) "" else when (session.decision?.findings?.firstOrNull { it.code == "LIMB_OUT" }?.params?.get("side")) {
        "top" -> "↓"
        "bottom" -> "↑"
        "left" -> if (observation?.frontCamera == true) "→" else "←"
        "right" -> if (observation?.frontCamera == true) "←" else "→"
        else -> ""
    }
    val guidance = listOf(arrow, session.prompt.ifBlank { if (sign) controls.message else "" }).filter { it.isNotBlank() }.joinToString(" ")
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val frameHeight = with(androidx.compose.ui.platform.LocalDensity.current) { window.height.toDp() } * if (portrait) .56f else .72f
    Viewfinder(frameHeight, portrait, fill, guidance, sign, if (stage == SessionState.CAPTURE) session.recordedMs else null,
        controls.countdown, loading = !controls.ready) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        LandmarkOverlay(observation, session.decision)
        if (stage == SessionState.SETUP) KeepClearOverlay(session,observation?.frontCamera == true)
        if (session.profile == Profile.TALK && session.script.isNotBlank() && stage == SessionState.CAPTURE) {
            val lines = remember(session.script) { session.script.trim().split(Regex("\\s+")).chunked(8) }
            val line = (session.voicedMs / 3000L).toInt().coerceAtMost(lines.lastIndex)
            Text(lines[line].joinToString(" "), Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Tokens.scrim).padding(horizontal = 16.dp, vertical = 12.dp),
                color = Tokens.onScrim, style = MaterialTheme.typography.titleMedium)
        }
    }
    val device = remember(owner, view) {
        DeviceCamera(context, owner, view, perception::analyze, perception::close) { controls.message = it }
    }
    DisposableEffect(device) {
        onDispose { device.close(); controls.camera = null }
    }
    LaunchedEffect(device) {
        try {
            device.open(session.profile == Profile.SIGN || session.profile == Profile.TALK) {
                if (session.state in listOf(SessionState.PREFLIGHT,SessionState.SETUP)) session.configure(device.profile)
            }
            session.configure(device.profile)
            controls.camera = device
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.w("Solake","Camera open failed",e)
            controls.message = e.message ?: "Camera unavailable"
        }
    }

    if (stage == SessionState.PREFLIGHT) PreflightPanel(context,session,controls,preflight,portrait) { MicrophoneRoute(context) }
    if (stage == SessionState.CAPTURE && session.audioWarning.isNotEmpty()) Notice(session.audioWarning, tone = Tone.WARNING, icon = androidx.compose.material.icons.Icons.Outlined.MicOff)
    if (sign && perception.lowHandContrast) Notice("Use a background that contrasts with your hands.", tone = Tone.WARNING)
    if (controls.ready && !device.supervisesVideo) {
        Notice("This camera supports rehearsal analysis. Video records without live supervision.")
    }
    if (stage == SessionState.SETUP && (session.profile == Profile.TRAVEL || session.regionToMark != null)) {
        val label = session.regionToMark
        if (label != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Notice("Tap two opposite corners of the $label in the preview.", Modifier.weight(1f), tone = Tone.BRAND,
                icon = androidx.compose.material.icons.Icons.Outlined.TouchApp)
            GhostButton("Cancel", session::cancelRegion)
        } else OutlineButton(if (session.spec.keepClear.isEmpty()) "Mark a background region" else "Adjust protected region",
            { session.askForRegion(session.spec.keepClear.keys.lastOrNull() ?: "background") }, Modifier.fillMaxWidth(),
            icon = androidx.compose.material.icons.Icons.Outlined.CropFree)
    }
    if (controls.message.isNotBlank() && !sign) Notice(controls.message)
    actions()

    if (stage != SessionState.CAPTURE) session.studioPhoto?.let { PhotoStudio(it, controls, session.language) }
    if (session.bestPhotos.isNotEmpty() && stage != SessionState.CAPTURE) GlassCard {
        SectionHeader("Best photos", "${session.bestPhotos.size} picked")
        session.bestPhotos.forEachIndexed { i, (uri, rank) -> PhotoPreview(uri, "${i+1}. ${rank.reason}") }
    }
    if (stage != SessionState.CAPTURE) Disclosure("Camera controls", debug, { debug = !debug }, icon = androidx.compose.material.icons.Icons.Outlined.Tune) {
        val buttons = listOf("1×" to CameraCommand.SetZoom(1f), "2×" to CameraCommand.SetZoom(2f),
            "EV +1" to CameraCommand.SetExposureSteps(1),
            "Meter centre" to CameraCommand.MeterOn(NormRect(.4f,.4f,.6f,.6f)),
            "30 fps" to CameraCommand.SetFps(30), "60 fps" to CameraCommand.SetFps(60),
            "Low-light boost" to CameraCommand.LowLightBoost(true), "Six photos" to null) +
            (controls.camera?.profile?.modes.orEmpty()).map { humanize(it.name) to CameraCommand.SetMode(it) }
        OutlineButton("Switch camera", {
            cameraAction(controls,scope) { device.switchLens(); session.configure(device.profile); controls.message = "Lens changed" }
        }, Modifier.fillMaxWidth(), enabled = controls.ready && !controls.busy, icon = androidx.compose.material.icons.Icons.Outlined.Cameraswitch)
        buttons.chunked(2).forEach { group -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            group.forEach { (label, command) ->
                OutlineButton(label, {
                    controls.busy = true
                    scope.launch {
                        try {
                            controls.message = if (command == null) {
                                "Saved ${session.capturePhotos(device,6)} photos"
                            }
                            else { device.execute(command); label }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { controls.message = e.message ?: "Camera command failed" }
                        finally { controls.busy = false }
                    }
                }, Modifier.weight(1f), enabled = controls.ready && !controls.busy, compact = true)
            }
            if (group.size == 1) Spacer(Modifier.weight(1f))
        } }
        var secondPerson by remember(perception) { mutableStateOf(perception.logSecondPerson) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Log a second person for evaluation", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = Tokens.fg)
            BrandSwitch(secondPerson) { secondPerson = it; perception.logSecondPerson = it }
        }
        Caption("Tracking at ${"%.1f".format(observationHz)} Hz")
        controls.camera?.let { bound ->
            Caption("Camera bind ${bound.bindMs} ms, photo bind ${bound.lastPhotoBindMs?.let { "$it ms" } ?: "not measured"}")
            Caption(ContractJson.json.encodeToString(DeviceProfile.serializer(), bound.profile))
        }
    }
}

/**
 * The viewfinder: the camera feed fitted to the shot's aspect inside a card, with the recording time, spoken guidance
 * as a caption, and the countdown drawn over it. With the front camera in a dark room the card turns warm white to
 * light the face ([fill]).
 */
@Composable
internal fun Viewfinder(height: androidx.compose.ui.unit.Dp, portrait: Boolean, fill: Boolean, guidance: String,
    large: Boolean, recordingMs: Long?, countdown: Int, loading: Boolean, feed: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Box(Modifier.fillMaxWidth().height(height).clip(shape).background(if (fill) Tokens.fill else Color.Transparent),
        contentAlignment = Alignment.Center) {
        // The frame hugs the feed, like SABER's bevelled mockup card.
        Box(Modifier.aspectRatio(if (portrait) 9f/16 else 16f/9, matchHeightConstraintsFirst = true).clip(shape)
            .background(Brush.verticalGradient(listOf(Tokens.cardTop, Tokens.card))).border(1.dp, Tokens.border, shape).padding(6.dp)) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Tokens.radiusXl)).background(Tokens.well)) {
            feed()
            Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(Tokens.radiusMd)).background(Tokens.scrim)
                .padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (recordingMs != null) Tokens.destructive else Tokens.success))
                Text(if (recordingMs != null) "REC ${clock(recordingMs)}" else "LIVE",
                    style = MaterialTheme.typography.labelSmall, color = Tokens.onScrim)
            }
            if (guidance.isNotBlank() && countdown == 0) Row(
                Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth().clip(RoundedCornerShape(Tokens.radiusXl))
                    .background(Tokens.scrim).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(androidx.compose.material.icons.Icons.Outlined.GraphicEq, null, Modifier.size(18.dp), tint = Tokens.brand)
                Text(guidance, color = Tokens.onScrim,
                    style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium)
            }
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Tokens.brand, strokeWidth = 2.dp)
            if (countdown > 0) Box(Modifier.fillMaxSize().background(Tokens.scrim), contentAlignment = Alignment.Center) {
                Text(countdown.toString(), color = Tokens.onScrim, style = MaterialTheme.typography.displayLarge)
            }
        }
        }
    }
}
