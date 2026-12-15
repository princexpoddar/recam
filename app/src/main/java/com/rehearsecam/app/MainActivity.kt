package com.rehearsecam.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState.*
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    var talkKey: ((Boolean) -> Unit)? = null
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val talk = talkKey
        val keys = listOf(android.view.KeyEvent.KEYCODE_VOLUME_UP, android.view.KeyEvent.KEYCODE_VOLUME_DOWN,
            android.view.KeyEvent.KEYCODE_HEADSETHOOK, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        if (talk != null && event.keyCode in keys) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) talk(true)
            if (event.action == android.view.KeyEvent.ACTION_UP) talk(false)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { SessionScreen() } }
    }
}

@Composable
internal fun SessionScreen(session: SessionController = viewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val director = remember(context) { com.rehearsecam.director.LocalDirector(context.applicationContext) }
    val power = remember(context) { context.getSystemService(android.os.PowerManager::class.java) }
    DisposableEffect(director) {
        val listener = android.os.PowerManager.OnThermalStatusChangedListener {
            director.thermal(it >= android.os.PowerManager.THERMAL_STATUS_SEVERE)
        }
        power.addThermalStatusListener(context.mainExecutor,listener)
        director.thermal(power.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_SEVERE)
        onDispose { power.removeThermalStatusListener(listener); director.close() }
    }
    val preferences = remember { context.getSharedPreferences("camera-guidance", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(session) {
        session.setLevelMode(if (preferences.getBoolean("strict-level", false)) com.rehearsecam.contracts.LevelMode.STRICT
            else com.rehearsecam.contracts.LevelMode.RELAXED)
    }
    val stage = session.state
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val controls = rememberCameraControls(stage !in listOf(IDLE, REVIEW), session)
    BackHandler(enabled = stage != IDLE) {
        if (!controls.busy) {
            if (stage == CAPTURE) controls.stop() else session.finish()
        }
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("RehearseCam", style = MaterialTheme.typography.headlineLarge)
            Text(stage.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleLarge)
            if (stage == IDLE) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.rehearsecam.contracts.Lang.entries.forEach { language ->
                        FilterChip(session.language == language, { session.language = language },
                            label = { Text(if (language == com.rehearsecam.contracts.Lang.HI) "हिन्दी" else "English") })
                    }
                }
                val directorStatus by director.status.collectAsState()
                if (directorStatus.isNotEmpty()) Text(directorStatus)
                Text("Choose your shot")
                Profile.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { profile ->
                            FilterChip(selected = session.profile == profile, onClick = { session.select(profile) },
                                label = { Text(profile.name.lowercase().replaceFirstChar { it.uppercase() }) })
                        }
                    }
                }
            } else Text(session.profile.name.lowercase().replaceFirstChar { it.uppercase() })
            if (stage in listOf(IDLE, PREFLIGHT, SETUP)) {
                Text("Camera level")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.rehearsecam.contracts.LevelMode.entries.forEach { mode ->
                        FilterChip(session.spec.levelMode == mode, onClick = {
                            session.setLevelMode(mode)
                            preferences.edit().putBoolean("strict-level", mode == com.rehearsecam.contracts.LevelMode.STRICT).apply()
                        }, label = { Text("${mode.name.lowercase().replaceFirstChar { it.uppercase() }} · ±${mode.toleranceDegrees.toInt()}°") })
                    }
                }
            }
            if (stage == SETUP) ShotOptions(session)
            if (session.profile == Profile.TALK && stage in listOf(IDLE, SETUP))
                OutlinedTextField(session.script, { session.script = it }, label = { Text("Teleprompter script") })
            if (session.prompt.isNotBlank()) Text(session.prompt)
            if (stage == CAPTURE) Text("Recording · ${session.recordedMs/1000} s")
            if (stage == REVIEW) session.report?.let { ReviewPanel(session,it,director) }
            if (stage !in listOf(IDLE, REVIEW)) CameraPanel(controls, session)
            if (stage != IDLE) InputPanel(controls, session.language) { text ->
                val command = session.parse(text)
                if (command != null) dispatch(command,session,controls,scope)
                else scope.launch {
                    try { runDirector(context,text,director,session,controls,scope) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { controls.message=e.message ?: "Director unavailable" }
                }
            }
            if (stage == REVIEW && controls.message.isNotBlank()) Text(controls.message)
            Button(enabled = !controls.busy && (stage != PREFLIGHT || controls.preflightOk && controls.ready) &&
                (stage !in listOf(ARMED, CAPTURE) || controls.ready),
                onClick = {
                    when (stage) {
                        ARMED -> controls.start(session)
                        CAPTURE -> controls.stop()
                        else -> session.advance()
                    }
                }) {
                Text(when (stage) {
                    IDLE -> "Prepare shot"
                    PREFLIGHT -> "Continue to setup"
                    SETUP -> "Rehearse"
                    REHEARSAL -> if (session.plan == null) "Plan framing" else "Verify new rehearsal"
                    ARMED -> "Start take"
                    CAPTURE -> "Stop take"
                    REVIEW -> "Another take"
                })
            }
            if (stage !in listOf(IDLE, CAPTURE)) OutlinedButton(enabled = !controls.busy, onClick = session::finish) { Text("End session") }
            session.archive?.let {
                if (stage == IDLE) ArchivePanel(it, session::rankTakes)
                it.error.collectAsState().value?.let { message -> Text(message) }
            }
        }
    }
}
