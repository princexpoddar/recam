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

/** What the camera screen's sheets need from the live camera. */
internal class CameraEnv(
    val perception: com.rehearsecam.perception.FramePerception,
    val preflight: PreflightWindow,
    val device: DeviceCamera,
    val thermal: com.rehearsecam.perception.ThermalPolicy,
    val portrait: Boolean,
    val observationHz: Float,
    val debug: Boolean,
    val setDebug: (Boolean) -> Unit,
)

/** The pose score that counts as matched and starts the hold before the shutter fires. */
private const val POSE_SHOOT_SCORE = 82

internal enum class CameraSheet { PLAN, SETTINGS, STUDIO, CHECKS, CREATIVE }

/** Spoken and audible guidance must stop before CameraX opens the recording microphone. */
internal fun guidanceBlocked(stage: SessionState, isPhoto: Boolean, busy: Boolean): Boolean =
    stage == SessionState.CAPTURE || (stage == SessionState.ARMED && !isPhoto && busy)

internal class CameraControls(private val scope: kotlinx.coroutines.CoroutineScope) {
    var dictate: (() -> Unit)? by mutableStateOf(null)
    var keyframe: (() -> ByteArray?)? = null
    var say: ((Utterance) -> Unit)? = null
    var quietGuidance: (() -> Unit)? = null
    var camera by mutableStateOf<DeviceCamera?>(null)
    val ready get() = camera != null
    var cameraPermitted by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var preflightOk by mutableStateOf(false)
    var message by mutableStateOf("")
    var listening by mutableStateOf(false)
    var handsFree by mutableStateOf(false)
    var planning by mutableStateOf(false)
    var voiceReady by mutableStateOf(false)
    var preparingVoice by mutableStateOf(false)
    /** Whether the pose picker strip is open. */
    var poseStrip by mutableStateOf(false)
    /** The pose template the outline shows, by id, or null when the pose guide is off. */
    var pose by mutableStateOf<String?>(null)
    /** How closely the live pose matches [pose]. */
    var poseMatch by mutableStateOf<com.rehearsecam.perception.PoseMatch?>(null)
    /** Displayed width over height of the preview the outline is drawn on. */
    @Volatile var poseAspect = 9f / 16f
    /** The direction currently shown as the viewfinder subtitle. */
    var caption by mutableStateOf("")
    /** A standing warning about the setup, such as low hand contrast. */
    var notice by mutableStateOf("")
    /** Hands-free listening as the user set it with the microphone button. */
    var handsFreeOn by mutableStateOf(true)
    /** The sheet open over the camera, if any. */
    var sheet by mutableStateOf<CameraSheet?>(null)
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
                quietGuidance?.invoke()
                if (delaySeconds == 0) {
                    androidx.compose.runtime.withFrameNanos { }
                    // Give stopped speaker audio time to drain before opening the recording microphone.
                    kotlinx.coroutines.delay(200)
                }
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
internal fun CameraPanel(controls: CameraControls, session: SessionController, modifier: Modifier = Modifier,
    topInset: androidx.compose.ui.unit.Dp = 0.dp, extras: @Composable (CameraEnv) -> Unit = {}) {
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
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val lifecycleState by owner.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(lifecycleState) { if (lifecycleState == androidx.lifecycle.Lifecycle.State.RESUMED)
        permitted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    SideEffect { controls.cameraPermitted = permitted }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permitted = it[Manifest.permission.CAMERA] == true
    }
    if (!permitted) {
        Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) { GlassCard {
            IconTile(androidx.compose.material.icons.Icons.Outlined.Videocam)
            Text("Camera access", style = MaterialTheme.typography.titleMedium, color = Tokens.fg)
            Lede("Solake watches the preview on this phone to frame and guide the shot. Nothing leaves the device.")
            val settings = requested && (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
            PrimaryButton(if (settings) "Open app settings" else "Allow camera and microphone", {
                if (settings) context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package",context.packageName,null)))
                else { requested = true; request.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
            })
        } }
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
        perception.studioPreview = !thermal.poseOnly && (session.showFormatPreviews ||
            session.reference != null && stage in listOf(SessionState.SETUP, SessionState.REHEARSAL))
        perception.objectRegion = session.spec.objectRegion.takeIf { session.spec.tracksObject || session.profile == Profile.COOKING }
            ?: session.referenceRegion.takeIf { session.reference != null }
        perception.objectOnly = session.spec.subject == Subject.OBJECT
        perception.watchGestures = controls.waiting == VideoStart.THUMB ||
            stage == SessionState.CAPTURE && session.spec.videoStop == VideoStop.PALM
        perception.preparingVoice = controls.preparingVoice
    }
    var observation by remember { mutableStateOf<FrameObs?>(null) }
    val voice = remember(context, session, controls) {
        com.rehearsecam.voice.VoiceOutput(context,
            canPlay = { !guidanceBlocked(session.state, session.spec.isPhoto, controls.busy) },
            torch = { controls.camera?.torch(it) })
    }
    LaunchedEffect(voice,session.language) { voice.language(session.language) }
    DisposableEffect(voice,view) {
        controls.quietGuidance = voice::quiet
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
        onDispose { controls.keyframe = null; controls.say = null; controls.quietGuidance = null; voice.close() }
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
        var poseHeldNs = 0L
        var poseShot = false
        var lastGuide: String? = null
        var poseTipNs = 0L
        var issueNs = 0L
        var hadIssue = false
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
            val quietTake = guidanceBlocked(session.state, session.spec.isPhoto, controls.busy)
            val visual = session.profile == Profile.SIGN
            val decision = session.decision
            if (!controls.busy) decision?.camera?.forEach { commands.trySend(session.revision to it) }
            if (controls.sheet == null && !session.plannerOpen && !controls.busy && controls.ready && !session.spec.isPhoto) {
                val signal = controls.cues.update(session.state, controls.waiting, session.spec.videoStop,
                    frame, decision?.framingReady == true)
                controls.palmSeconds = controls.cues.palmSeconds
                when (signal) {
                    CaptureCues.Signal.START -> controls.start(session, if (controls.waiting == VideoStart.THUMB) session.spec.afterThumbSeconds else 0)
                    CaptureCues.Signal.STOP -> controls.stop()
                    CaptureCues.Signal.NONE -> Unit
                }
            } else controls.cues.reset()
            if (controls.sheet == null && session.profile != Profile.SIGN && controls.pose == null && session.spec.isPhoto && !session.plannerOpen && session.spec.trigger == Trigger.MANUAL &&
                frame.freshHands && hold.update(frame.hands,frame.tNanos) == Gesture.VICTORY)
                dispatch(Command.Photos(session.spec.count),session,controls,scope)
            if (controls.sheet == null && decision?.fireShutter == true && session.state == SessionState.ARMED && session.spec.isPhoto && !session.plannerOpen) dispatch(Command.Photos(session.spec.count),session,controls,scope)
            if (controls.sheet == null && !quietTake && !visual && session.spec.guidance == Guidance.SPOKEN && !session.plannerOpen) decision?.utterances?.filter {
                (!perception.thermal.poseOnly || it.priority == Priority.CRITICAL) && !(session.state == SessionState.SETUP && it.findingCode == "SUBJECT_LOST")
            }?.forEach(voice::speak)
            // Say so when a problem the person was told about is fixed, so the guidance doesn't only nag.
            val stageNow = session.state
            if (decision?.utterances?.any { it.priority != Priority.INFO } == true) hadIssue = true
            if (decision?.findings?.any { it.severity != Priority.INFO } == true) issueNs = frame.tNanos
            else if (hadIssue && frame.tNanos - issueNs > 1_500_000_000L &&
                stageNow in listOf(SessionState.SETUP, SessionState.ARMED, SessionState.REHEARSAL) && controls.pose == null && !session.sceneOnly) {
                hadIssue = false
                controls.say?.invoke(Utterance("That's it. Hold right there.", Priority.GUIDANCE, "PRAISE"))
            }
            // Pose guide: score the live pose against the outline, nudge, and shoot once it's held.
            val guide = com.rehearsecam.perception.PoseGuide.byId(controls.pose)?.takeIf { session.spec.isPhoto }
            if (lastGuide != controls.pose || guide == null) poseShot = false
            lastGuide = controls.pose
            if (guide == null) { controls.poseMatch = null; poseHeldNs = 0L } else {
                val match = com.rehearsecam.perception.PoseGuide.match(guide, frame.pose, controls.poseAspect)
                controls.poseMatch = match
                if (match == null || match.score < POSE_SHOOT_SCORE - 8) poseShot = false
                val canShoot = stageNow in listOf(SessionState.SETUP, SessionState.ARMED) && session.spec.trigger == Trigger.MANUAL && !controls.busy && controls.ready &&
                    !session.plannerOpen && controls.countdown == 0 && controls.sheet == null
                if (match != null && match.score >= POSE_SHOOT_SCORE && canShoot && !poseShot) {
                    if (poseHeldNs == 0L) {
                        poseHeldNs = frame.tNanos
                        controls.say?.invoke(Utterance("Lovely. Hold it.", Priority.GUIDANCE, "POSE_MATCH"))
                    } else if (frame.tNanos - poseHeldNs > 900_000_000L) {
                        poseShot = true; poseHeldNs = 0L
                        dispatch(Command.Photos(session.spec.count), session, controls, scope)
                    }
                } else {
                    poseHeldNs = 0L
                    val tip = match?.tip
                    if (tip != null && canShoot && frame.tNanos - poseTipNs > 6_000_000_000L) {
                        poseTipNs = frame.tNanos
                        controls.say?.invoke(Utterance(tip, Priority.GUIDANCE, "POSE_GUIDE"))
                    }
                }
            }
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
    SideEffect { controls.caption = caption }
    Box(modifier.background(Tokens.well)) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = topInset)
            .aspectRatio(if (cropPortrait ?: portrait) 9f/16 else 16f/9)
            .background(if (fill) Tokens.fill else Tokens.well)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        BoxWithConstraints(Modifier.fillMaxSize()) {
            SideEffect { controls.poseAspect = maxWidth.value / maxHeight.value }
            StudioOverlay(session, perception, observation)
        }
        controls.pose?.takeIf { session.spec.isPhoto }?.let { id -> PoseOutline(id, observation, controls) }
        if (debug || session.spec.tracksObject) LandmarkOverlay(if (session.spec.tracksObject) observation?.copy(pose=null,hands=emptyList(),face=null) else observation, session.decision)
        if (stage == SessionState.SETUP) KeepClearOverlay(session,observation?.frontCamera == true)
        if (session.profile == Profile.TALK && session.script.isNotBlank() && stage == SessionState.CAPTURE) {
            val lines = remember(session.script) { session.script.trim().split(Regex("\\s+")).chunked(8) }
            val line = (session.voicedMs / 3000L).toInt().coerceAtMost(lines.lastIndex)
            Text(lines[line].joinToString(" "), Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Tokens.scrim).padding(horizontal = 16.dp, vertical = 12.dp),
                color = Tokens.onScrim, style = MaterialTheme.typography.titleMedium)
        }
            if (!controls.ready) CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = Tokens.onScrim, strokeWidth = 2.dp)
            if (controls.countdown > 0) Box(Modifier.fillMaxSize().background(Tokens.scrim), contentAlignment = Alignment.Center) {
                Text(controls.countdown.toString(), color = Tokens.onScrim,
                    style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"))
            }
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

    extras(CameraEnv(perception, preflight, device, thermal, portrait, observationHz, debug, { debug = it }))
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
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(76.dp).clip(CircleShape).border(4.dp, ring.copy(alpha = if (enabled) 1f else .3f), CircleShape)
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            val inner = ring.copy(alpha = if (enabled) 1f else .3f)
            when (kind) {
                ShutterKind.STOP -> Box(Modifier.size(28.dp).clip(RoundedCornerShape(Tokens.radiusSm + 2.dp)).background(inner))
                ShutterKind.PHOTO -> Box(Modifier.size(60.dp).clip(CircleShape).background(inner))
                // Video: a white disc with a black record dot, so it reads apart from the photo shutter without colour.
                ShutterKind.RECORD -> Box(Modifier.size(60.dp).clip(CircleShape).background(inner), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(Color.Black))
                }
            }
        }
    }
}
