package com.rehearsecam.app

import android.view.KeyEvent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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
        Command.Start -> if (session.state == ARMED) controls.start(session)
        Command.Stop -> if (session.state == CAPTURE) controls.stop()
        Command.Again -> if (session.state == REVIEW) session.advance()
        Command.Rehearse -> if (session.state == SETUP) session.advance()
        Command.Check -> if (session.state == REHEARSAL) session.advance()
        Command.Closer, Command.Wider -> if (session.state != CAPTURE) cameraAction(controls,scope) {
            device.execute(CameraCommand.SetZoom(device.zoom * if (command == Command.Closer) 1.15f else 1f/1.15f))
        }
        is Command.Photos -> if (session.state in listOf(SETUP,REHEARSAL,ARMED)) cameraAction(controls,scope) {
            device.burst(command.n.coerceIn(1,8)) { uri,mode,zoom -> session.archive?.submit { photo(uri,mode,zoom) } }
        }
    }
}

@Composable
internal fun InputPanel(controls: CameraControls, language: Lang, submit: (String) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(submit)
    val input = remember(context) { OnDeviceInput(context, { latest(it) }, { controls.message = it }) }
    val activity = context as? MainActivity
    DisposableEffect(input,activity,language) {
        activity?.talkKey = { down ->
            controls.listening = down
            if (down) input.start(if (language == Lang.HI) Locale.forLanguageTag("hi-IN") else Locale.ENGLISH) else input.release()
        }
        onDispose { activity?.talkKey = null; controls.listening = false; input.close() }
    }
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = !show }) { Text("Voice and text commands") }
    if (show) {
        Text("Hold a volume or headset button to speak. Release to finish.")
        var command by remember { mutableStateOf("") }
        OutlinedTextField(command, { command = it }, label = { Text("Command") }, singleLine = true)
        TextButton(onClick = { latest(command); command = "" }, enabled = command.isNotBlank()) { Text("Run command") }
    }
}
