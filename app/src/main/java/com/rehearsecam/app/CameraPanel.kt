package com.rehearsecam.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rehearsecam.camera.DeviceCamera
import com.rehearsecam.contracts.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class CameraControls(private val scope: kotlinx.coroutines.CoroutineScope) {
    var camera by mutableStateOf<DeviceCamera?>(null)
    val ready get() = camera != null
    var busy by mutableStateOf(false)
    var preflightOk by mutableStateOf(false)
    var message by mutableStateOf("")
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
                device.start(onStarted = { session.startTake(device.supervisesVideo); busy = false }, onFinish = { uri, error ->
                busy = false

                message = error ?: "Take saved"
                if (session.state == SessionState.CAPTURE) {
                    if (uri != null && error == null) session.recorded(uri) else session.finish()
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
internal fun CameraPanel(controls: CameraControls, session: SessionController) {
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
        Button(onClick = { request.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) {
            Text("Allow camera and microphone")
        }
        return
    }
    var debug by remember { mutableStateOf(false) }
    val thermal = thermalPolicy(context,debug)
    val perception = remember(owner, view) { com.rehearsecam.perception.FramePerception(context.applicationContext) }
    SideEffect { perception.thermal = thermal; session.pressure(thermal.maxHz == 0) }
    SideEffect { perception.state = stage; perception.profile = session.profile }
    var observation by remember { mutableStateOf<FrameObs?>(null) }
    val voice = remember(context) { com.rehearsecam.voice.VoiceOutput(context) { controls.camera?.torch(it) } }
    DisposableEffect(voice) { onDispose { voice.close() } }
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
    LaunchedEffect(perception, voice) {
        perception.frames.collect { frame ->
            if (session.state == SessionState.PREFLIGHT) preflight.update(frame,perception.contrast)
            observation = frame
            session.observe(frame)
            val quietTake = session.state == SessionState.CAPTURE && session.profile == Profile.DANCE
            val visual = session.profile == Profile.SIGN
            val decision = session.decision
            decision?.camera?.forEach { commands.trySend(it) }
            when (hold.update(frame.hands, frame.tNanos)) {
                Gesture.THUMB_UP -> dispatch(Command.Start,session,controls,scope)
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
    val portrait = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_PORTRAIT
    if (stage == SessionState.PREFLIGHT) PreflightPanel(context,session,controls,preflight,portrait)
    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Box(Modifier.aspectRatio(if (portrait) 9f/16 else 16f/9, matchHeightConstraintsFirst = true)) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            LandmarkOverlay(observation, session.decision)
            if (controls.countdown > 0) Text(controls.countdown.toString(),Modifier.align(androidx.compose.ui.Alignment.Center),
                color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.displayLarge)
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
            device.open(session.profile == Profile.SIGN) {
                if (session.state in listOf(SessionState.PREFLIGHT,SessionState.SETUP)) session.configure(device.profile)
            }
            session.configure(device.profile)
            controls.camera = device
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.w("RehearseCam","Camera open failed",e)
            controls.message = e.message ?: "Camera unavailable"
        }
    }
    if (controls.ready && !device.supervisesVideo) {
        Text("This camera supports rehearsal analysis. Video records without live supervision.")
    }
    TextButton(onClick = { debug = !debug }) { Text("Camera controls") }
    if (debug && stage != SessionState.CAPTURE) {
        OutlinedButton(enabled = controls.ready && !controls.busy, onClick = {
            cameraAction(controls,scope) { device.switchLens(); session.configure(device.profile); controls.message = "Lens changed" }
        }) { Text("Switch camera") }
        val actions = listOf("1×" to CameraCommand.SetZoom(1f), "2×" to CameraCommand.SetZoom(2f),
            "EV +1" to CameraCommand.SetExposureSteps(1),
            "Meter centre" to CameraCommand.MeterOn(NormRect(.4f,.4f,.6f,.6f)),
            "30 fps" to CameraCommand.SetFps(30), "60 fps" to CameraCommand.SetFps(60),
            "Low-light boost" to CameraCommand.LowLightBoost(true), "Six photos" to null) +
            (controls.camera?.profile?.modes.orEmpty()).map { it.name to CameraCommand.SetMode(it) }
        controls.camera?.let { bound ->
            Text(ContractJson.json.encodeToString(DeviceProfile.serializer(), bound.profile))
            Text("Camera bind ${bound.bindMs} ms · Photo bind ${bound.lastPhotoBindMs?.let { "${it} ms" } ?: "unmeasured"}")
        }
        actions.chunked(2).forEach { group -> Row {
            group.forEach { (label, command) ->
                OutlinedButton(enabled = controls.ready && !controls.busy, onClick = {
                    controls.busy = true
                    scope.launch {
                        try {
                            controls.message = if (command == null) {
                                val saved = device.burst(6) { uri, mode, zoom ->
                                    session.archive?.submit { photo(uri, mode, zoom) }
                                }
                                "Saved ${saved.size} photos"
                            }
                            else { device.execute(command); label }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { controls.message = e.message ?: "Camera command failed" }
                        finally { controls.busy = false }
                    }
                }) { Text(label) }
            }
        } }
    }

    if (session.profile == Profile.SIGN) {
        val prompt = session.prompt.ifBlank { controls.message }
        if (prompt.isNotBlank()) Surface(color = androidx.compose.ui.graphics.Color.Black) {
            Text(prompt, Modifier.padding(8.dp), color = androidx.compose.ui.graphics.Color.White,
                style = MaterialTheme.typography.headlineSmall)
        }
    }
    if (controls.message.isNotBlank()) Text(controls.message)
}
