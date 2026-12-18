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
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    var dictate: (() -> Unit)? by mutableStateOf(null)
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
    fun cancelCountdown() { countdownJob?.cancel(); if (countdown > 0) busy = false; countdown = 0 }
    var waiting by mutableStateOf<VideoStart?>(null)
        private set
    val cues = CaptureCues()
    var palmSeconds by mutableIntStateOf(0)
    fun clearStart() {
        cancelCountdown()
        waiting = null
        cues.reset()
        palmSeconds = 0
    }
    fun cancelStart(session: SessionController) {
        clearStart()
        session.disarm()
    }
    fun beginVideo(session: SessionController, fromVoice: Boolean = false) {
        if (busy || !ready || session.spec.isPhoto) return
        val direct = session.state == SessionState.SETUP
        if (!session.recordAnyway() && !session.armDirect()) return
        when (val mode = session.spec.videoStart) {
            VideoStart.FRAMED, VideoStart.THUMB -> {
                cues.reset()
                waiting = mode
            }
            VideoStart.TIMER -> start(session, session.spec.delaySeconds)
            VideoStart.MANUAL -> start(session, if (direct && !fromVoice) 0 else 3)
        }
    }
    fun photoTimer(seconds: Int, shoot: () -> Unit) {
        if (busy) return
        busy = true
        countdownJob = scope.launch {
            for (n in seconds downTo 1) { countdown = n; kotlinx.coroutines.delay(1000) }
            countdown = 0; busy = false
            shoot()
        }
    }
    fun start(session: SessionController, delaySeconds: Int = 0) {
        if (busy || session.state != SessionState.ARMED) return
        val device = camera ?: return
        waiting = null
        cues.reset()
        palmSeconds = 0
        val limit = session.spec.stopAfterSeconds?.takeIf { session.spec.videoStop == VideoStop.TIMED }
        busy = true
        countdownJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            try {
                if (delaySeconds == 0) androidx.compose.runtime.withFrameNanos { }
                for (number in delaySeconds downTo 1) { countdown = number; kotlinx.coroutines.delay(1000) }
                countdown = 0
                if (camera !== device || session.state != SessionState.ARMED) { busy = false; return@launch }
                device.start(limitSeconds = limit, onStarted = {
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
            controls.clearStart()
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
    DisposableEffect(meterActive, useVoiceAudio, perception, session.plannerOpen) {
        val meter = if (meterActive && (!session.plannerOpen || useVoiceAudio)) com.rehearsecam.perception.SoundMeter(context.applicationContext) else null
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
        perception.objectRegion = session.spec.objectRegion.takeIf { session.spec.tracksObject }
        perception.objectOnly = session.spec.subject == Subject.OBJECT
        perception.watchGestures = controls.waiting == VideoStart.THUMB ||
            stage == SessionState.CAPTURE && session.spec.videoStop == VideoStop.PALM
        perception.preparingVoice = controls.preparingVoice
    }
    var observation by remember { mutableStateOf<FrameObs?>(null) }
    val voice = remember(context) { com.rehearsecam.voice.VoiceOutput(context) { controls.camera?.torch(it) } }
    LaunchedEffect(voice,session.language) { voice.language(session.language) }
    DisposableEffect(voice,view) {
        controls.say = { if (session.spec.guidance == Guidance.SPOKEN && !session.plannerOpen && session.profile != Profile.SIGN) voice.speak(it) }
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
            if (session.spec.guidance == Guidance.SPOKEN && session.profile != Profile.SIGN) plan.utterances.forEach(voice::speak)
        }
    }
    val commands = remember { kotlinx.coroutines.channels.Channel<Pair<Long,CameraCommand>>(32) }
    LaunchedEffect(commands) {
        for ((revision,command) in commands) {
            if (session.revision != revision || controls.busy) continue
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
            if (!controls.busy) decision?.camera?.forEach { commands.trySend(session.revision to it) }
            if (!session.plannerOpen && !controls.busy && controls.ready && !session.spec.isPhoto) {
                val signal = controls.cues.update(session.state, controls.waiting, session.spec.videoStop,
                    frame, decision?.framingReady == true)
                controls.palmSeconds = controls.cues.palmSeconds
                when (signal) {
                    CaptureCues.Signal.START -> controls.start(session)
                    CaptureCues.Signal.STOP -> controls.stop()
                    CaptureCues.Signal.NONE -> Unit
                }
            } else controls.cues.reset()
            if (session.spec.isPhoto && !session.plannerOpen && session.spec.trigger == Trigger.MANUAL &&
                frame.freshHands && hold.update(frame.hands,frame.tNanos) == Gesture.VICTORY)
                dispatch(Command.Photos(session.spec.count),session,controls,scope)
            if (decision?.fireShutter == true && session.state == SessionState.ARMED && session.spec.isPhoto && !session.plannerOpen) dispatch(Command.Photos(session.spec.count),session,controls,scope)
            if (!quietTake && !visual && session.spec.guidance == Guidance.SPOKEN && !session.plannerOpen) decision?.utterances?.filter {
                (!perception.thermal.poseOnly || it.priority == Priority.CRITICAL) && !(session.state == SessionState.SETUP && it.findingCode == "SUBJECT_LOST")
            }?.forEach(voice::speak)
            decision?.findings?.firstOrNull { it.params["onset"] == "true" && it.severity != Priority.INFO }?.let {
                if (!quietTake && !session.plannerOpen && (visual || session.spec.guidance == Guidance.SPOKEN)) voice.cue(it.severity == Priority.CRITICAL, visual, !visual)
            }
        }
    }
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val portrait = configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val fill = !session.spec.tracksObject && observation?.let { it.frontCamera && (it.luma.face ?: it.luma.global) < .42f } == true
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
    val frameHeight = with(androidx.compose.ui.platform.LocalDensity.current) { window.height.toDp() } * if (portrait) .58f else .5f
    val caption = when {
        stage == SessionState.CAPTURE && controls.palmSeconds > 0 ->
            "Stopping in ${controls.palmSeconds}… Lower your hand to cancel"
        stage == SessionState.CAPTURE && session.spec.videoStop == VideoStop.PALM &&
            (controls.camera?.supervisesVideo != true || thermal.poseOnly) -> "Palm detection paused. Use Stop or a volume button."
        stage == SessionState.ARMED && controls.waiting == VideoStart.THUMB && thermal.poseOnly ->
            "Gesture detection paused. Tap Record now to start."
        stage == SessionState.ARMED && controls.waiting == VideoStart.THUMB -> "Hold a thumbs-up to start"
        stage == SessionState.ARMED && controls.waiting == VideoStart.FRAMED -> "Waiting for your subject to stay in frame"
        session.spec.guidance == Guidance.QUIET || session.plannerOpen -> ""
        session.regionToMark != null -> "Tap two opposite corners of the ${session.regionToMark}."
        session.spec.tracksObject && stage == SessionState.SETUP && session.regionToMark == null -> when {
            session.spec.objectRegion == null -> "Tap your product to set focus and framing."
            observation?.objectBox == null -> "Product lost. Select it again."
            observation!!.luma.clippedHigh > .12f -> "Turn the product slightly to reduce glare."
            session.decision?.safeRegion?.let { safe -> observation?.objectBox?.let { it.x0 < safe.x0 || it.x1 > safe.x1 || it.y0 < safe.y0 || it.y1 > safe.y1 } } == true -> "Leave a little space around the product."
            session.spec.productView == "detail" && observation!!.objectBox!!.let { maxOf(it.x1-it.x0,it.y1-it.y0) } < .55f -> "Move closer to fill the frame with the detail."
            session.spec.productView == "flat lay" && kotlin.math.abs(observation!!.imu.pitchDeg) in 15f..75f -> "Hold the phone parallel to the surface."
            else -> "Product in frame"
        }
        else -> guidance
    }
    val cropPortrait = (!session.spec.landscape).takeIf { session.spec.fixedOrientation }
    Viewfinder(frameHeight, cropPortrait ?: portrait, fill, caption, sign, if (stage == SessionState.CAPTURE) session.recordedMs else null,
        controls.countdown, loading = !controls.ready) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        if (debug || session.spec.tracksObject) LandmarkOverlay(if (session.spec.tracksObject) observation?.copy(pose=null,hands=emptyList(),face=null) else observation, session.decision)
        if (stage == SessionState.SETUP) KeepClearOverlay(session,observation?.frontCamera == true)
        if (session.profile == Profile.TALK && session.script.isNotBlank() && stage == SessionState.CAPTURE) {
            val lines = remember(session.script) { session.script.trim().split(Regex("\\s+")).chunked(8) }
            val line = (session.voicedMs / 3000L).toInt().coerceAtMost(lines.lastIndex)
            Text(lines[line].joinToString(" "), Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Tokens.scrim).padding(horizontal = 16.dp, vertical = 12.dp),
                color = Tokens.onScrim, style = MaterialTheme.typography.titleMedium)
        }
    }
    val previewLook = com.rehearsecam.perception.PhotoLooks.all.find { session.spec.isPhoto && it.name == session.spec.look }
    DisposableEffect(view,previewLook) {
        val paint = previewLook?.let { android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(it.matrix) } }
        view.setLayerType(if (paint == null) android.view.View.LAYER_TYPE_NONE else android.view.View.LAYER_TYPE_HARDWARE,paint)
        onDispose { view.setLayerType(android.view.View.LAYER_TYPE_NONE,null) }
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

    LaunchedEffect(controls.camera,cropPortrait) {
        val bound = controls.camera ?: return@LaunchedEffect
        try { bound.setPortraitCrop(cropPortrait) }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { controls.message = e.message ?: "Camera couldn't apply the selected crop" }
    }

    actions()
    if (stage == SessionState.PREFLIGHT) PreflightPanel(context,session,controls,preflight,portrait) { MicrophoneRoute(context) }
    if (stage == SessionState.CAPTURE && session.audioWarning.isNotEmpty()) Notice(session.audioWarning, tone = Tone.WARNING, icon = androidx.compose.material.icons.Icons.Outlined.MicOff)
    if (sign && perception.lowHandContrast) Notice("Use a background that contrasts with your hands.", tone = Tone.WARNING)
    if (controls.ready && !session.spec.isPhoto && !device.supervisesVideo) {
        Notice("This camera supports rehearsal analysis. Video records without live supervision.")
    }
    if (stage == SessionState.SETUP && !controls.busy && (session.profile == Profile.TRAVEL || session.regionToMark != null)) {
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
    if (stage == SessionState.SETUP && session.spec.isPhoto) session.studioPhoto?.let { PhotoStudio(it, controls, session.language, session.studioSpec) }
    if (session.bestPhotos.isNotEmpty() && stage == SessionState.SETUP) GlassCard {
        SectionHeader("Best photos", "${session.bestPhotos.size} picked")
        session.bestPhotos.forEachIndexed { i, (uri, rank) -> PhotoPreview(uri, "${i+1}. ${rank.reason}") }
    }
    if (stage != SessionState.CAPTURE) Disclosure("Camera", debug, { debug = !debug }, icon = androidx.compose.material.icons.Icons.Outlined.Tune) {
        val buttons = listOf("1×" to CameraCommand.SetZoom(1f), "2×" to CameraCommand.SetZoom(2f),
            "EV +1" to CameraCommand.SetExposureSteps(1),
            "Meter centre" to CameraCommand.MeterOn(NormRect(.4f,.4f,.6f,.6f)),
            "30 fps" to CameraCommand.SetFps(30), "60 fps" to CameraCommand.SetFps(60),
            "Low-light boost" to CameraCommand.LowLightBoost(true), "Six photos" to null) +
            (controls.camera?.profile?.modes.orEmpty()).map { humanize(it.name) to CameraCommand.SetMode(it) }
        OutlineButton("Switch camera", {
            cameraAction(controls,scope) { device.switchLens(); session.changeSpec(session.spec.copy(objectRegion=null)); session.configure(device.profile); controls.message = "Lens changed" }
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
                            else {
                                device.execute(command)
                                if (command is CameraCommand.SetZoom) session.changeSpec(session.spec.copy(lockZoom=true))
                                if (command is CameraCommand.SetExposureSteps) session.changeSpec(session.spec.copy(lockExposure=true))
                                label
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { controls.message = e.message ?: "Camera command failed" }
                        finally { controls.busy = false }
                    }
                }, Modifier.weight(1f), enabled = controls.ready && !controls.busy, compact = true)
            }
            if (group.size == 1) Spacer(Modifier.weight(1f))
        } }
        var diagnostics by remember { mutableStateOf(false) }
        GhostButton(if (diagnostics) "Hide diagnostics" else "Show diagnostics", { diagnostics = !diagnostics }, inline = true)
        if (diagnostics) {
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
}

/**
 * The viewfinder: the camera feed fitted to the shot's aspect, the tally light with the recording time, and the spoken
 * direction as a subtitle. With the front camera in a dark room the surround turns warm white to light the face ([fill]).
 */
@Composable
internal fun Viewfinder(height: androidx.compose.ui.unit.Dp, portrait: Boolean, fill: Boolean, guidance: String,
    large: Boolean, recordingMs: Long?, countdown: Int, loading: Boolean, feed: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Box(Modifier.fillMaxWidth().height(height).clip(shape).background(if (fill) Tokens.fill else Tokens.well),
        contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(if (portrait) 9f/16 else 16f/9, matchHeightConstraintsFirst = true).background(Tokens.well)) {
            feed()
        }
        Row(Modifier.align(Alignment.TopStart).padding(12.dp).clip(RoundedCornerShape(Tokens.radiusMd)).background(Tokens.scrim)
            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TallyDot(8.dp, lit = recordingMs != null || !loading)
            Text(if (recordingMs != null) "Rec ${clock(recordingMs)}" else if (loading) "Starting" else "Live",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = Tokens.onScrim)
        }
        if (guidance.isNotBlank() && countdown == 0) Text(guidance,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(Tokens.radiusMd)).background(Tokens.scrim).padding(horizontal = 12.dp, vertical = 8.dp),
            color = Tokens.onScrim, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge.copy(color = Tokens.onScrim))
        if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = Tokens.onScrim, strokeWidth = 2.dp)
        if (countdown > 0) Box(Modifier.fillMaxSize().background(Tokens.scrim), contentAlignment = Alignment.Center) {
            Text(countdown.toString(), color = Tokens.onScrim,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"))
        }
    }
}

/** What the shutter does now: take a photo, start recording or stop. */
internal enum class ShutterKind { PHOTO, RECORD, STOP }

/** The shutter: a white ring around a white disc for photos, a red disc to record, a red square to stop. */
@Composable
internal fun Shutter(kind: ShutterKind, label: String, enabled: Boolean, onClick: () -> Unit) {
    val ring = Tokens.fg
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(76.dp).clip(CircleShape).border(4.dp, ring.copy(alpha = if (enabled) 1f else .3f), CircleShape)
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            val inner = when (kind) { ShutterKind.PHOTO -> ring; else -> Tokens.tally }.copy(alpha = if (enabled) 1f else .3f)
            if (kind == ShutterKind.STOP) Box(Modifier.size(28.dp).clip(RoundedCornerShape(Tokens.radiusSm + 2.dp)).background(inner))
            else Box(Modifier.size(60.dp).clip(CircleShape).background(inner))
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (enabled) Tokens.mutedFg else Tokens.subtle)
    }
}
