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
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.director.CapturePlanner
import com.rehearsecam.director.ShotPlanner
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
        // The app is dark in every system theme, so the bars always draw light icons.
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
    var firstOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    // Open the camera before the first frame is drawn, so launch never shows the home screen.
    if (firstOpen) { firstOpen = false; session.openCamera() }
    val stage = session.state
    val videoAction = when (session.spec.videoStart) {
        VideoStart.MANUAL -> if (stage == ARMED) "Start take" else "Record video"
        VideoStart.TIMER -> "Start video timer"
        VideoStart.FRAMED -> "Wait for framing"
        VideoStart.THUMB -> "Wait for thumbs-up"
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val controls = rememberCameraControls(stage !in listOf(IDLE, REVIEW), session)
    BackHandler(enabled = stage != IDLE) {
        if (stage == REVIEW && session.exportingVersion != null) return@BackHandler
        if (controls.countdown > 0) controls.cancelStart(session)
        else if (!controls.busy) {
            when {
                stage == CAPTURE -> controls.stop()
                stage == ARMED -> controls.cancelStart(session)
                session.plannerOpen -> session.showPlanner(false)
                else -> session.finish()
            }
        }
    }
    var editJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val planShot: (String) -> Unit = { text ->
        editJob?.cancel()
        editJob = scope.launch {
            controls.planning = true
            try {
                editShot(text, session, if (director.available) { prompt -> director.turn(prompt) } else null)
            } finally { controls.planning = false }
            if (!session.plannerOpen && session.state == SETUP) controls.message = ShotPlanner.describe(session.spec)
        }
    }
    val submit: (String) -> Unit = { text ->
        val command = session.parse(text)
        if (session.plannerOpen) planShot(text)
        else if (command != null) dispatch(command,session,controls,scope)
        else if (stage == SETUP && (!director.available || CapturePlanner.recognizes(session.spec,text))) planShot(text)
        else scope.launch {
            try { runDirector(context,text,director,session,controls,scope) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { controls.message=e.message ?: "Director unavailable" }
        }
    }
    // Hands-free speech runs all the time, so only short grammar commands act; anything else is ignored.
    val heard: (String) -> Unit = { text ->
        if (!session.plannerOpen && controls.sheet == null) session.parse(text)?.let { command ->
            if (session.state == CAPTURE && command != Command.Stop) return@let
            controls.message = "Heard \"$text\""
            dispatch(command,session,controls,scope)
        }
    }
    val setLevel: (LevelMode) -> Unit = { mode ->
        session.setLevelMode(mode)
        preferences.edit().putBoolean("strict-level", mode == LevelMode.STRICT).apply()
    }
    Surface(modifier = Modifier.fillMaxSize(), color = Tokens.background) {
        when (stage) {
            IDLE -> Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = Tokens.gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppHeader {
                    Segmented(Lang.entries, session.language, { if (it == Lang.HI) "हिन्दी" else "English" },
                        { session.language = it }, Modifier.width(150.dp), height = 38.dp)
                }
                val directorStatus by director.status.collectAsState()
                HomeContent(session, directorStatus, setLevel)
                PrimaryButton("Open camera", session::openCamera, enabled = !controls.busy)
                session.archive?.let {
                    ArchivePanel(it, session::rankTakes)
                    it.error.collectAsState().value?.let { message -> Notice(message, tone = Tone.WARNING) }
                }
            }
            REVIEW -> Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = Tokens.gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppHeader { OutlineButton("Back to camera", session::advance, enabled = !controls.busy && session.exportingVersion == null, compact = true) }
                Text("Review", style = MaterialTheme.typography.headlineMedium, color = Tokens.fg)
                session.report?.let { ReviewPanel(session, it, if (director.available) { prompt -> director.turn(prompt) } else null) }
                if (controls.message.isNotBlank()) Caption(controls.message)
                PrimaryButton("Another take", session::advance, enabled = !controls.busy && session.exportingVersion == null)
                InputPanel(controls, session.language, stage, submit, heard, false, ui = false)
            }
            else -> CameraScreen(session, controls, scope, videoAction, planShot, submit, heard, setLevel)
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
    Column(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("What are you filming?", style = MaterialTheme.typography.headlineMedium, color = Tokens.fg)
        Lede("Pick a shot. Solake frames it with you, talks you through every take and reviews it when you stop. " +
            "Everything runs on this phone.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader("Shot")
        Profile.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { profile ->
                    ChoiceCard(profileIcon(profile), profileName(profile), profileDetail.getValue(profile),
                        session.profile == profile, { session.select(profile) }, Modifier.weight(1f))
                }
            }
        }
    }
    LevelCard(session, setLevel)
    if (session.profile == Profile.TALK) ScriptField(session)
    if (directorStatus.isNotEmpty()) Caption(directorStatus)
}

@Composable
internal fun LevelCard(session: SessionController, setLevel: (LevelMode) -> Unit) = GlassCard(spacing = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(androidx.compose.material.icons.Icons.Outlined.Straighten)
        Column(Modifier.weight(1f)) {
            Text("Camera level", style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
            Caption("How level the phone must be before you record")
        }
    }
    Segmented(LevelMode.entries, session.spec.levelMode,
        { "${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }} ±${it.toleranceDegrees.toInt()}°" },
        setLevel)
}

@Composable
internal fun ScriptField(session: SessionController) = GlassCard(spacing = 10.dp) {
    SectionHeader("Teleprompter script", "${session.script.trim().split(Regex("\\s+")).count { it.isNotBlank() }} words")
    OutlinedTextField(session.script, { session.script = it }, Modifier.fillMaxWidth(),
        placeholder = { Text("Paste or type what you will say") }, minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = RoundedCornerShape(Tokens.radiusXl), colors = fieldColors())
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Tokens.brand, unfocusedBorderColor = Tokens.border, cursorColor = Tokens.brand,
    focusedContainerColor = Tokens.card, unfocusedContainerColor = Tokens.card,
    focusedTextColor = Tokens.fg, unfocusedTextColor = Tokens.fg,
    focusedPlaceholderColor = Tokens.subtle, unfocusedPlaceholderColor = Tokens.subtle)
