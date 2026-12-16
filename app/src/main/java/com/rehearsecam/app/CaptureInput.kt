package com.rehearsecam.app

import androidx.compose.material.icons.outlined.*
import android.view.KeyEvent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.contracts.SessionState.*
import com.rehearsecam.voice.OnDeviceInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

internal fun cameraAction(controls: CameraControls, scope: CoroutineScope, run: suspend () -> Unit) {
    if (controls.busy || !controls.ready) return
    controls.busy = true
    scope.launch {
        try { run() } catch (e: CancellationException) { throw e }
        catch (e: Exception) { controls.message = e.message ?: "Command failed" }
        finally { controls.busy = false }
    }
}

internal fun dispatch(command: Command, session: SessionController, controls: CameraControls, scope: CoroutineScope) {
    if (controls.busy) return
    if (command == Command.Again && session.state == REVIEW) { session.advance(); return }
    val device = controls.camera ?: return
    when (command) {
        Command.Start -> if (session.state == ARMED || session.recordAnyway()) controls.start(session)
        Command.Stop -> if (session.state == CAPTURE) controls.stop()
        Command.Again -> if (session.state == REVIEW) session.advance()
        Command.Rehearse -> if (session.state == SETUP) session.advance()
        Command.Check -> if (session.state == REHEARSAL) session.advance()
        Command.Closer, Command.Wider -> if (session.state != CAPTURE) cameraAction(controls,scope) {
            device.execute(CameraCommand.SetZoom(device.zoom * if (command == Command.Closer) 1.15f else 1f/1.15f))
        }
        is Command.Photos -> if (session.state in listOf(SETUP,REHEARSAL,ARMED)) cameraAction(controls,scope) {
            controls.message = "Saved ${session.capturePhotos(device,command.n.coerceIn(1,8))} photos"
        }
    }
}

@Composable
internal fun InputPanel(controls: CameraControls, language: Lang, stage: SessionState, submit: (String) -> Unit, heard: (String) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(submit)
    val latestHeard by rememberUpdatedState(heard)
    val input = remember(context) { OnDeviceInput(context, { text, held -> if (held) latest(text) else latestHeard(text) },
        { controls.message = it }) }
    val activity = context as? MainActivity
    val locale = if (language == Lang.HI) Locale.forLanguageTag("hi-IN") else Locale.ENGLISH
    DisposableEffect(input,activity,language) {
        activity?.talkKey = { down ->
            controls.listening = down
            if (down) input.start(locale) else input.release()
        }
        onDispose { activity?.talkKey = null; controls.listening = false; input.close() }
    }
    val preferences = remember(context) { context.getSharedPreferences("camera-guidance", android.content.Context.MODE_PRIVATE) }
    var handsFree by remember { mutableStateOf(preferences.getBoolean("hands-free", true)) }
    val resumed = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
    val micGranted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    // The recorder owns the microphone during a take, so hands-free listening pauses between "start" and the review.
    val active = handsFree && micGranted && resumed == androidx.lifecycle.Lifecycle.State.RESUMED &&
        stage in listOf(PREFLIGHT, SETUP, REHEARSAL, ARMED, REVIEW)
    DisposableEffect(input, active, language) {
        controls.handsFree = active
        input.handsFree(if (active) locale else null)
        onDispose { controls.handsFree = false; input.handsFree(null) }
    }
    var show by remember { mutableStateOf(false) }
    Disclosure("Voice and text commands", show, { show = !show }, icon = androidx.compose.material.icons.Icons.Outlined.KeyboardVoice) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Hands-free voice", androidx.compose.ui.Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            BrandSwitch(handsFree) { handsFree = it; preferences.edit().putBoolean("hands-free", it).apply() }
        }
        Caption(when {
            controls.listening -> "Listening. Release the button to finish."
            active -> "Listening for commands. Say \"rehearse\", \"check\", \"start\" or \"take three photos\". " +
                "Show an open palm or press a volume button to stop a take."
            handsFree && stage == CAPTURE -> "Paused while recording. Show an open palm or press a volume button to stop."
            else -> "Hold a volume or headset button to speak. Try \"rehearse\", \"start\" or \"take three photos\"."
        }, color = if (controls.listening || active) Tokens.brand else Tokens.mutedFg)
        var command by remember { mutableStateOf("") }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(command, { command = it }, androidx.compose.ui.Modifier.weight(1f),
                placeholder = { Text("Type a command") }, singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(Tokens.radiusXl), colors = fieldColors())
            OutlineButton("Run command", { latest(command); command = "" }, enabled = command.isNotBlank(), compact = true)
        }
    }
}
