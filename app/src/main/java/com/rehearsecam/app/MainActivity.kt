package com.rehearsecam.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.LevelMode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState.*
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    var talkKey: ((Boolean) -> Unit)? = null
    // Activity.dispatchKeyEvent is public API; lint mistakes the override for androidx.core's restricted one.
    @android.annotation.SuppressLint("RestrictedApi")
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
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { RehearseTheme { SessionScreen() } }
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
    val submit: (String) -> Unit = { text ->
        val command = session.parse(text)
        if (command != null) dispatch(command,session,controls,scope)
        else scope.launch {
            try { runDirector(context,text,director,session,controls,scope) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { controls.message=e.message ?: "Director unavailable" }
        }
    }
    val setLevel: (LevelMode) -> Unit = { mode ->
        session.setLevelMode(mode)
        preferences.edit().putBoolean("strict-level", mode == LevelMode.STRICT).apply()
    }
    Surface(modifier = Modifier.fillMaxSize(), color = Tokens.paper) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Tokens.gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            TopBar {
                if (stage == IDLE) Segmented(Lang.entries, session.language, { if (it == Lang.HI) "हिन्दी" else "English" },
                    { session.language = it }, Modifier.width(184.dp))
                else if (stage != CAPTURE) QuietButton("End session", session::finish, enabled = !controls.busy)
            }
            if (stage == IDLE) {
                val directorStatus by director.status.collectAsState()
                HomeContent(session, directorStatus, setLevel)
                PrimaryButton("Prepare shot", session::advance, enabled = !controls.busy)
                session.archive?.let {
                    ArchivePanel(it, session::rankTakes)
                    it.error.collectAsState().value?.let { message -> Notice(message, warning = true) }
                }
                return@Column
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Heading(profileName(session.profile))
                StepTrack(stage)
            }
            if (stage == REVIEW) session.report?.let { ReviewPanel(session, it, if (director.available) { prompt -> director.turn(prompt) } else null) }
            val primary: @Composable () -> Unit = {
                PrimaryButton(
                    when (stage) {
                        PREFLIGHT -> "Continue to setup"
                        SETUP -> "Rehearse"
                        REHEARSAL -> if (session.plan == null) "Plan framing" else "Verify new rehearsal"
                        ARMED -> "Start take"
                        CAPTURE -> "Stop take"
                        else -> "Another take"
                    },
                    onClick = {
                        when (stage) {
                            ARMED -> controls.start(session)
                            CAPTURE -> controls.stop()
                            else -> session.advance()
                        }
                    },
                    enabled = !controls.busy && (stage != PREFLIGHT || controls.preflightOk && controls.ready) &&
                        (stage !in listOf(ARMED, CAPTURE) || controls.ready),
                    danger = stage in listOf(ARMED, CAPTURE))
            }
            if (stage == REVIEW) {
                if (controls.message.isNotBlank()) Caption(controls.message)
                primary()
            } else CameraPanel(controls, session) {
                primary()
                if (stage in listOf(PREFLIGHT, SETUP)) Section("Camera level") { LevelChoice(session, setLevel) }
                if (stage == SETUP) ShotOptions(session)
                if (session.profile == Profile.TALK && stage == SETUP) ScriptField(session)
            }
            InputPanel(controls, session.language, submit)
        }
    }
}

private val profileDetail = mapOf(
    Profile.DANCE to "Full body, every move kept in frame",
    Profile.SIGN to "Hands and face, high contrast",
    Profile.TALK to "Head and shoulders, steady and level",
    Profile.TRAVEL to "You and the place behind you",
    Profile.COOKING to "Hands, counter and the pan",
    Profile.PRODUCT to "The object, sharp and centred",
)

internal fun profileName(profile: Profile) = profile.name.lowercase().replaceFirstChar { it.uppercase() }

@Composable
internal fun HomeContent(session: SessionController, directorStatus: String, setLevel: (LevelMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading("What are you filming?")
        Lede("Pick a shot. RehearseCam frames it with you, guides the take and reviews it.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Profile.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { profile ->
                    ChoiceCard(profileName(profile), profileDetail.getValue(profile), session.profile == profile,
                        { session.select(profile) }, Modifier.weight(1f))
                }
            }
        }
    }
    Section("Camera level") { LevelChoice(session, setLevel) }
    if (session.profile == Profile.TALK) ScriptField(session)
    if (directorStatus.isNotEmpty()) Caption(directorStatus)
}

@Composable
private fun LevelChoice(session: SessionController, setLevel: (LevelMode) -> Unit) =
    Segmented(LevelMode.entries, session.spec.levelMode,
        { "${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }} ±${it.toleranceDegrees.toInt()}°" },
        setLevel)

@Composable
private fun ScriptField(session: SessionController) =
    OutlinedTextField(session.script, { session.script = it }, Modifier.fillMaxWidth(),
        label = { Text("Teleprompter script") }, minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = MaterialTheme.shapes.medium)
