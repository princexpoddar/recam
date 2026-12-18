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
    LaunchedEffect(Unit) {
        if (firstOpen) { firstOpen = false; session.openCamera() }
    }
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
            editShot(text, session, if (director.available) { prompt -> director.turn(prompt) } else null)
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
        if (!session.plannerOpen) session.parse(text)?.let { command ->
            controls.message = "Heard \"$text\""
            dispatch(command,session,controls,scope)
        }
    }
    val setLevel: (LevelMode) -> Unit = { mode ->
        session.setLevelMode(mode)
        preferences.edit().putBoolean("strict-level", mode == LevelMode.STRICT).apply()
    }
    Surface(modifier = Modifier.fillMaxSize(), color = Tokens.background) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = Tokens.gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppHeader {
                if (stage == IDLE) Segmented(Lang.entries, session.language, { if (it == Lang.HI) "हिन्दी" else "English" },
                    { session.language = it }, Modifier.width(150.dp), height = 38.dp)
                else if (stage != CAPTURE) OutlineButton("End session", session::finish, enabled = !controls.busy, compact = true)
            }
            if (stage == IDLE) {
                val directorStatus by director.status.collectAsState()
                HomeContent(session, directorStatus, setLevel)
                PrimaryButton("Open camera", session::openCamera, enabled = !controls.busy)
                OutlineButton("Prepare shot", session::advance, Modifier.fillMaxWidth(), enabled = !controls.busy)
                session.archive?.let {
                    ArchivePanel(it, session::rankTakes)
                    it.error.collectAsState().value?.let { message -> Notice(message, tone = Tone.WARNING) }
                }
                return@Column
            }
            if (stage == SETUP) Segmented(Medium.entries, if (session.spec.isPhoto) Medium.PHOTO else Medium.VIDEO,
                { humanize(it.name) }, { if (!controls.busy) { session.changeSpec(session.spec.copy(medium=it)); controls.message = "" } })
            if (stage in listOf(REHEARSAL, PREFLIGHT)) Caption(stepName(stage))
            if (stage == REVIEW) session.report?.let { ReviewPanel(session, it, if (director.available) { prompt -> director.turn(prompt) } else null) }
            val primary: @Composable () -> Unit = {
                val shutter = when {
                    stage == CAPTURE -> ShutterKind.STOP
                    stage in listOf(SETUP, ARMED) -> if (session.spec.isPhoto) ShutterKind.PHOTO else ShutterKind.RECORD
                    else -> null
                }
                if (shutter != null) Shutter(shutter,
                    when (stage) {
                        SETUP -> if (!session.spec.isPhoto) videoAction else when (session.spec.trigger) {
                            Trigger.MANUAL -> "Take photo"
                            Trigger.TIMER -> "Start photo timer"
                            Trigger.WHEN_READY -> "Take when ready"
                        }
                        ARMED -> if (session.spec.isPhoto) "Take photo now" else if (controls.waiting != null) "Record now" else videoAction
                        else -> "Stop take"
                    },
                    enabled = !controls.busy && controls.ready,
                    onClick = {
                        when (stage) {
                            SETUP -> if (!session.spec.isPhoto) controls.beginVideo(session)
                                else dispatch(Command.Start,session,controls,scope)
                            ARMED -> when {
                                session.spec.isPhoto -> dispatch(Command.Photos(session.spec.count),session,controls,scope)
                                controls.waiting != null -> controls.start(session)
                                else -> controls.beginVideo(session)
                            }
                            else -> controls.stop()
                        }
                    })
                else PrimaryButton(
                    when (stage) {
                        PREFLIGHT -> "Continue to setup"
                        SETUP -> if (!session.spec.isPhoto) videoAction else when (session.spec.trigger) {
                            Trigger.MANUAL -> "Take photo"
                            Trigger.TIMER -> "Start photo timer"
                            Trigger.WHEN_READY -> "Take when ready"
                        }
                        REHEARSAL -> if (session.plan == null) "Plan framing" else "Verify new rehearsal"
                        ARMED -> if (session.spec.isPhoto) "Take photo now" else if (controls.waiting != null) "Record now" else videoAction
                        CAPTURE -> "Stop take"
                        else -> "Another take"
                    },
                    onClick = {
                        when (stage) {
                            SETUP -> if (!session.spec.isPhoto) controls.beginVideo(session)
                                else dispatch(Command.Start,session,controls,scope)
                            ARMED -> when {
                                session.spec.isPhoto -> dispatch(Command.Photos(session.spec.count),session,controls,scope)
                                controls.waiting != null -> controls.start(session)
                                else -> controls.beginVideo(session)
                            }
                            CAPTURE -> controls.stop()
                            else -> session.advance()
                        }
                    },
                    enabled = !controls.busy && (stage !in listOf(SETUP,PREFLIGHT) || controls.ready) &&
                        (stage !in listOf(ARMED, CAPTURE) || controls.ready),
                    danger = stage in listOf(ARMED, CAPTURE),
                    icon = when (stage) {
                        ARMED -> androidx.compose.material.icons.Icons.Outlined.FiberManualRecord
                        CAPTURE -> androidx.compose.material.icons.Icons.Outlined.StopCircle
                        REVIEW -> androidx.compose.material.icons.Icons.Outlined.Replay
                        else -> arrowIcon
                    })
            }
            if (stage == REVIEW) {
                if (controls.message.isNotBlank()) Caption(controls.message)
                primary()
            } else CameraPanel(controls, session) {
                primary()
                if (stage == ARMED && session.spec.isPhoto) Caption("Waiting for a steady, sharp frame. You can take it now.")
                if (stage == ARMED && session.spec.isPhoto) GhostButton("Cancel automatic shutter",session::disarm)
                if (stage == ARMED && !session.spec.isPhoto && !controls.busy)
                    GhostButton("Back to setup",{ controls.cancelStart(session) })
                if (controls.countdown > 0) GhostButton("Cancel timer",{ controls.cancelStart(session) })
                if (stage == CAPTURE) {
                    val shot = session.spec
                    when (shot.videoStop) {
                        VideoStop.TIMED -> Caption("Recording for ${shot.stopAfterSeconds}s · Stop anytime")
                        VideoStop.PALM -> Caption("Hold an open palm for 3s to stop. Lower it to cancel.")
                        VideoStop.MANUAL -> Caption("Tap Stop or press a volume button.")
                    }
                }
                if (stage == SETUP && !controls.busy) {
                    if (session.spec.tracksObject && session.regionToMark == null) OutlineButton("Select product", { session.askForRegion("product") })
                    ShotChat(session, controls, planShot)
                    Caption(ShotPlanner.describe(session.spec))
                    if (!session.spec.isPhoto && !session.spec.tracksObject)
                        OutlineButton("Rehearse", session::advance, compact = true)
                }
                if (stage == REHEARSAL && !session.canRecordAnyway)
                    OutlineButton("Record now", { if (session.armDirect()) controls.start(session) }, enabled=controls.ready && !controls.busy)
                if (session.canRecordAnyway) {
                    Caption("Framing hasn't passed after ${session.failedChecks} checks. You can still record: " +
                        "Solake keeps guiding you and marks every moment out of frame in the review.")
                    OutlineButton("Record anyway", { controls.beginVideo(session) },
                        enabled = !controls.busy && controls.ready)
                }
                if (stage == PREFLIGHT) LevelCard(session, setLevel)
                if (stage == SETUP && !controls.busy) ShotOptions(session)
                if (session.profile == Profile.TALK && stage == SETUP) ScriptField(session)
            }
            InputPanel(controls, session.language, stage, submit, heard, session.plannerOpen && stage == SETUP)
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
private fun ScriptField(session: SessionController) = GlassCard(spacing = 10.dp) {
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
