package com.rehearsecam.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.contracts.SessionState.*
import com.rehearsecam.director.ShotPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TopBarHeight = 56.dp

/**
 * The camera, laid out like a phone's own camera app: the feed fills the screen, small icons along the top, the
 * scene carousel, shutter, last photo and lens switch along the bottom. Everything else opens in a sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CameraScreen(session: SessionController, controls: CameraControls, scope: CoroutineScope, videoAction: String,
    planShot: (String) -> Unit, submit: (String) -> Unit, heard: (String) -> Unit, setLevel: (LevelMode) -> Unit) {
    val stage = session.state
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val sideControls = maxWidth > maxHeight
        val rail = if (sideControls) (maxWidth * .42f).coerceAtMost(360.dp) else 0.dp
        Box(Modifier.fillMaxSize().padding(end = rail)) {
            CameraPanel(controls, session, Modifier.fillMaxSize(), topInset = statusTop + TopBarHeight) { env ->
                CameraSheets(session, controls, scope, env, planShot, submit, setLevel)
            }
            val marking = session.regionToMark
            if (controls.cameraPermitted && marking == null) TopBar(session, controls, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            if (marking != null) Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().height(TopBarHeight),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tap two corners of the $marking", color = Tokens.onScrim)
                Chip("Cancel", Icons.Outlined.Close) { session.cancelRegion() }
            }
            Toast(controls, Modifier.align(Alignment.TopCenter).padding(top = statusTop + TopBarHeight + 12.dp))
            PoseScore(session, controls, Modifier.align(Alignment.TopCenter).padding(top = statusTop + TopBarHeight + 52.dp))
        }
        val placement = if (sideControls) Modifier.align(Alignment.CenterEnd).width(rail)
            .safeDrawingPadding().verticalScroll(rememberScrollState()) else
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
        if (controls.cameraPermitted && session.regionToMark == null) Column(placement) {
            Direction(session, controls)
            if (controls.poseStrip && session.spec.isPhoto && stage in listOf(SETUP, ARMED)) PosePicker(controls)
            StageActions(session, controls, scope)
            ControlBand(session, controls, scope, videoAction)
        }
    }
    InputPanel(controls, session.language, stage, submit, heard, session.plannerOpen && stage == SETUP, ui = false)
}

/** A small white icon button over the feed. [on] draws a faint disc behind it. */
@Composable
private fun BarIcon(icon: ImageVector, label: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).then(if (on) Modifier.background(Color.White.copy(alpha = .16f)) else Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = Tokens.onScrim.copy(alpha = if (enabled) 1f else .35f))
    }
}

@Composable
private fun TopBar(session: SessionController, controls: CameraControls, modifier: Modifier) {
    val stage = session.state
    val spec = session.spec
    val editable = stage in listOf(SETUP, PREFLIGHT) && !controls.busy
    val context = LocalContext.current
    Row(modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (stage != CAPTURE) {
            BarIcon(Icons.Outlined.Settings, "Settings") { controls.sheet = CameraSheet.SETTINGS }
            val (timerIcon, timerLabel) = timerState(spec)
            BarIcon(timerIcon, timerLabel, on = timerLabel != "Timer off", enabled = editable) {
                session.changeSpec(nextTimer(spec)); controls.message = timerState(session.spec).second
            }
            val (guideIcon, guideLabel) = when (spec.guidance) {
                Guidance.SPOKEN -> Icons.Outlined.VolumeUp to "Spoken directions"
                Guidance.VISUAL -> Icons.Outlined.Subtitles to "On-screen directions"
                Guidance.QUIET -> Icons.Outlined.VolumeOff to "Directions off"
            }
            BarIcon(guideIcon, guideLabel, enabled = editable) {
                val next = when (spec.guidance) { Guidance.SPOKEN -> Guidance.VISUAL; Guidance.VISUAL -> Guidance.QUIET; Guidance.QUIET -> Guidance.SPOKEN }
                session.changeSpec(spec.copy(guidance = next))
                controls.message = when (next) { Guidance.SPOKEN -> "Spoken directions"; Guidance.VISUAL -> "On-screen directions"; Guidance.QUIET -> "Directions off" }
            }
            if (spec.isPhoto && !(session.sceneMode && spec.profile == Profile.TRAVEL)) BarIcon(Icons.Outlined.AccessibilityNew, if (controls.pose != null) "Pose guide on" else "Pose guide",
                on = controls.pose != null || controls.poseStrip, enabled = stage in listOf(SETUP, ARMED)) {
                controls.poseStrip = !controls.poseStrip
            }
            if (spec.isPhoto) BarIcon(Icons.Outlined.Crop, if (spec.bothOrientations) "Vertical and horizontal on" else "Vertical and horizontal off",
                on = spec.bothOrientations, enabled = editable) {
                session.changeSpec(spec.copy(bothOrientations = !spec.bothOrientations))
                controls.message = if (session.spec.bothOrientations) "Each photo also saves a vertical and a horizontal cut" else "Single photo"
            }
            BarIcon(if (controls.handsFreeOn) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                if (controls.handsFreeOn) "Hands-free voice on" else "Hands-free voice off", on = controls.handsFree) {
                controls.handsFreeOn = !controls.handsFreeOn
                context.getSharedPreferences("camera-guidance", android.content.Context.MODE_PRIVATE).edit()
                    .putBoolean("hands-free", controls.handsFreeOn).apply()
                controls.message = if (controls.handsFreeOn) "Preparing voice…" else "Hands-free voice off"
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(RoundedCornerShape(Tokens.radiusMd)).background(if (stage == CAPTURE) Tokens.tally else Tokens.scrim)
            .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (stage != CAPTURE) TallyDot(8.dp, lit = controls.ready)
            Text(when {
                stage == CAPTURE -> "Rec ${clock(session.recordedMs)}"
                !controls.ready -> "Starting"
                stage == PREFLIGHT -> "Checks"
                stage == REHEARSAL -> "Rehearsal"
                stage == ARMED -> "Ready"
                session.sceneOnly -> "Scene"
                else -> "Live"
            }, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = if (stage == CAPTURE) Color.Black else Tokens.onScrim)
        }
    }
}

private fun timerState(spec: ShotSpec): Pair<ImageVector, String> = if (spec.isPhoto) when (spec.trigger) {
    Trigger.MANUAL -> Icons.Outlined.TimerOff to "Timer off"
    Trigger.TIMER -> (if (spec.delaySeconds >= 10) Icons.Outlined.Timer10 else Icons.Outlined.Timer3) to "Timer ${spec.delaySeconds} s"
    Trigger.WHEN_READY -> Icons.Outlined.CenterFocusWeak to "Shoot when steady"
} else when (spec.videoStart) {
    VideoStart.MANUAL -> Icons.Outlined.TimerOff to "Timer off"
    VideoStart.TIMER -> (if (spec.delaySeconds >= 10) Icons.Outlined.Timer10 else Icons.Outlined.Timer3) to "Start in ${spec.delaySeconds} s"
    VideoStart.FRAMED -> Icons.Outlined.CenterFocusWeak to "Start when you're in frame"
    VideoStart.THUMB -> Icons.Outlined.ThumbUp to "Start on thumbs-up"
}

private fun nextTimer(s: ShotSpec): ShotSpec = if (s.isPhoto) when {
    s.trigger == Trigger.MANUAL -> s.copy(trigger = Trigger.TIMER, delaySeconds = 3)
    s.trigger == Trigger.TIMER && s.delaySeconds < 10 -> s.copy(delaySeconds = 10)
    s.trigger == Trigger.TIMER -> s.copy(trigger = Trigger.WHEN_READY)
    else -> s.copy(trigger = Trigger.MANUAL)
} else when {
    s.videoStart == VideoStart.MANUAL -> s.copy(videoStart = VideoStart.TIMER, delaySeconds = 3)
    s.videoStart == VideoStart.TIMER && s.delaySeconds < 10 -> s.copy(delaySeconds = 10)
    s.videoStart == VideoStart.TIMER -> s.copy(videoStart = VideoStart.FRAMED)
    s.videoStart == VideoStart.FRAMED -> s.copy(videoStart = VideoStart.THUMB, afterThumbSeconds = 0)
    else -> s.copy(videoStart = VideoStart.MANUAL)
}

/** Short confirmations ("Timer 3 s", "Photo saved") that fade after a few seconds. */
@Composable
private fun Toast(controls: CameraControls, modifier: Modifier) {
    val message = controls.message
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(message) {
        shown = message
        if (message.isNotBlank()) { delay(3000); shown = "" }
    }
    if (shown.isNotBlank()) Text(shown, modifier.padding(horizontal = 24.dp).clip(RoundedCornerShape(Tokens.radiusMd))
        .background(Tokens.scrim).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall, color = Tokens.onScrim, textAlign = TextAlign.Center)
}

/** The spoken direction, as a subtitle just above the controls, plus any warning that needs attention. */
@Composable
private fun Direction(session: SessionController, controls: CameraControls) {
    val lines = listOfNotNull(
        controls.caption.takeIf { it.isNotBlank() },
        session.audioWarning.takeIf { it.isNotBlank() && session.state == CAPTURE },
        controls.notice.takeIf { it.isNotBlank() },
        controls.poseMatch?.tip?.takeIf { controls.pose != null && session.spec.isPhoto },
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { line ->
            Text(line, Modifier.clip(RoundedCornerShape(Tokens.radiusMd)).background(Tokens.scrim)
                .padding(horizontal = 12.dp, vertical = 8.dp),
                style = if (session.profile == Profile.SIGN) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                color = Tokens.onScrim, textAlign = TextAlign.Center)
        }
    }
}

/** A rounded pill action over the feed. [primary] is off-white, the rest are glass-dark. */
@Composable
private fun Chip(text: String, icon: ImageVector? = null, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = if (primary) Tokens.onScrim else Color.Black.copy(alpha = .55f)
    val fg = if (primary) Color.Black else Tokens.onScrim
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(bg.copy(alpha = if (enabled) bg.alpha else bg.alpha * .5f))
        .then(if (primary) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(18.dp)))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = fg) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = if (enabled) 1f else .5f))
    }
}

/** What the current step offers besides the shutter: plan, rehearse, verify, cancel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageActions(session: SessionController, controls: CameraControls, scope: CoroutineScope) {
    val stage = session.state
    val spec = session.spec
    val hint = when {
        controls.countdown > 0 -> null
        stage == ARMED && spec.isPhoto -> "Waiting for a steady, sharp frame"
        stage == ARMED && controls.waiting == VideoStart.THUMB -> "Hold a thumbs-up to start"
        stage == ARMED && controls.waiting == VideoStart.FRAMED -> "Starts when you're in frame"
        stage == CAPTURE -> when (spec.videoStop) {
            VideoStop.TIMED -> "Recording for ${spec.stopAfterSeconds} s"
            VideoStop.PALM -> "Hold an open palm for 3 s to stop"
            VideoStop.MANUAL -> if (controls.voiceReady && controls.handsFreeOn) "Say “stop recording” or tap stop" else "Tap stop or press a volume button"
        }
        stage == REHEARSAL && session.canRecordAnyway ->
            "Framing hasn't passed after ${session.failedChecks} checks. Record anyway and the review marks every moment out of frame"
        stage == REHEARSAL -> if (session.plan == null) "Do your widest move, then plan the framing" else "Repeat your widest move, then check"
        else -> null
    }
    hint?.let {
        Text(it, Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = Tokens.onScrim.copy(alpha = .8f), textAlign = TextAlign.Center)
    }
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            controls.countdown > 0 -> Chip("Cancel timer", Icons.Outlined.Close) { controls.cancelStart(session) }
            stage == SETUP && !controls.busy -> {
                val marking = session.regionToMark
                if (marking != null) {
                    Chip("Tap two corners of the $marking", Icons.Outlined.TouchApp) {}
                    Chip("Cancel", Icons.Outlined.Close) { session.cancelRegion() }
                } else {
                    Chip("Studio tools", Icons.Outlined.AutoAwesome) { controls.sheet = CameraSheet.CREATIVE }
                    Chip("Describe your shot", Icons.Outlined.ChatBubbleOutline) { session.showPlanner(true) }
                    if (!spec.isPhoto && !spec.tracksObject) Chip("Rehearse", Icons.AutoMirrored.Outlined.DirectionsRun) { session.advance() }
                    if (spec.tracksObject) Chip(if (spec.objectRegion == null) "Select product" else "Reselect product", Icons.Outlined.CropFree) {
                        session.askForRegion("product")
                    }
                    if (session.profile == Profile.TRAVEL) Chip(if (spec.keepClear.isEmpty()) "Mark landmark" else "Adjust landmark", Icons.Outlined.CropFree) {
                        session.askForRegion(spec.keepClear.keys.lastOrNull() ?: "background")
                    }
                }
            }
            stage == PREFLIGHT -> {
                Chip("Checks", Icons.Outlined.Checklist) { controls.sheet = CameraSheet.CHECKS }
                Chip("Continue", primary = true, enabled = controls.preflightOk && controls.ready) { session.advance() }
            }
            stage == REHEARSAL -> {
                Chip(if (session.plan == null) "Plan framing" else "Check rehearsal", primary = true, enabled = controls.ready) { session.advance() }
                if (session.canRecordAnyway) Chip("Record anyway", Icons.Outlined.FiberManualRecord, enabled = controls.ready && !controls.busy) {
                    controls.beginVideo(session)
                } else Chip("Skip and record", enabled = controls.ready && !controls.busy) { if (session.armDirect()) controls.start(session) }
            }
            stage == ARMED && !controls.busy -> Chip("Cancel", Icons.Outlined.Close) {
                if (spec.isPhoto) session.disarm() else controls.cancelStart(session)
            }
        }
    }
}

/** The dark band at the bottom: photo or video, zoom, scene carousel, then last photo, shutter and lens switch. */
@Composable
private fun ControlBand(session: SessionController, controls: CameraControls, scope: CoroutineScope, videoAction: String) {
    val stage = session.state
    val spec = session.spec
    val capture = stage == CAPTURE
    Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(top = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!capture) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            MediumSwitch(spec.isPhoto, enabled = stage == SETUP && !controls.busy) { photo ->
                // Scene is a photo mode; switching it to video films the full body instead.
                val mode = ShotMode.of(spec, session.sceneMode).let { if (!photo && it == ShotMode.SCENE) ShotMode.FULL_BODY else it }
                if (mode != ShotMode.SCENE) session.sceneMode = false
                session.changeSpec(spec.inMode(mode, photo))
            }
            Spacer(Modifier.weight(1f))
            ZoomPills(session, controls, scope)
        }
        if (!capture) ModePicker(ShotMode.of(spec, session.sceneMode), enabled = stage == SETUP && !controls.busy) { mode ->
            session.sceneMode = mode == ShotMode.SCENE
            if (mode == ShotMode.SCENE) controls.pose = null
            session.changeSpec(spec.inMode(mode, photo = mode.startsAsPhoto(spec.isPhoto)))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (!capture) LastPhoto(session.studioPhoto) { controls.sheet = CameraSheet.STUDIO }
            }
            val kind = when {
                capture -> ShutterKind.STOP
                spec.isPhoto -> ShutterKind.PHOTO
                else -> ShutterKind.RECORD
            }
            val label = when (stage) {
                CAPTURE -> "Stop recording"
                ARMED -> if (spec.isPhoto) "Take photo now" else if (controls.waiting != null) "Record now" else videoAction
                else -> if (!spec.isPhoto) videoAction else when (spec.trigger) {
                    Trigger.MANUAL -> "Take photo"
                    Trigger.TIMER -> "Start photo timer"
                    Trigger.WHEN_READY -> "Take when ready"
                }
            }
            Shutter(kind, label, enabled = controls.ready && !controls.busy && stage in listOf(SETUP, REHEARSAL, ARMED, CAPTURE)) {
                when (stage) {
                    SETUP -> if (!spec.isPhoto) controls.beginVideo(session) else dispatch(Command.Start, session, controls, scope)
                    REHEARSAL -> controls.beginVideo(session)
                    ARMED -> when {
                        spec.isPhoto -> dispatch(Command.Photos(spec.count), session, controls, scope)
                        controls.waiting != null -> controls.start(session)
                        else -> controls.beginVideo(session)
                    }
                    else -> controls.stop()
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (!capture) RoundIcon(Icons.Outlined.Cameraswitch, "Switch camera", enabled = controls.ready && !controls.busy) {
                    val device = controls.camera ?: return@RoundIcon
                    cameraAction(controls, scope) {
                        device.switchLens()
                        session.referenceRegion = null
                        session.changeSpec(session.spec.copy(objectRegion = null))
                        session.configure(device.profile)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = Tokens.onScrim.copy(alpha = if (enabled) 1f else .35f))
    }
}

/** Photo or video as two icons in a small track. */
@Composable
private fun MediumSwitch(photo: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .12f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(true to Icons.Outlined.PhotoCamera, false to Icons.Outlined.Videocam).forEach { (value, icon) ->
            val on = value == photo
            Box(Modifier.width(44.dp).fillMaxHeight().clip(RoundedCornerShape(15.dp))
                .then(if (on) Modifier.background(Tokens.onScrim) else Modifier)
                .clickable(enabled = enabled && !on, role = Role.RadioButton) { change(value) }
                .semantics { contentDescription = if (value) "Photo" else "Video" }, contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(18.dp), tint = if (on) Color.Black else Tokens.onScrim.copy(alpha = if (enabled) .8f else .35f))
            }
        }
    }
}

@Composable
private fun ZoomPills(session: SessionController, controls: CameraControls, scope: CoroutineScope) {
    val device = controls.camera
    val zoom = device?.zoom ?: 1f
    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = .12f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(1f, 2f).forEach { level ->
            val on = kotlin.math.abs(zoom - level) < .25f
            Box(Modifier.size(30.dp).clip(CircleShape).then(if (on) Modifier.background(Color.Black.copy(alpha = .6f)) else Modifier)
                .clickable(enabled = device != null && !controls.busy && session.state != CAPTURE, role = Role.Button) {
                    cameraAction(controls, scope) {
                        requireNotNull(controls.camera).execute(CameraCommand.SetZoom(level))
                        session.changeSpec(session.spec.copy(lockZoom = true))
                    }
                }, contentAlignment = Alignment.Center) {
                Text(if (on) "${level.toInt()}×" else "${level.toInt()}", style = MaterialTheme.typography.labelSmall,
                    color = Tokens.onScrim)
            }
        }
    }
}

/** The shot modes as a camera-style carousel. */
@Composable
private fun ModePicker(selected: ShotMode, enabled: Boolean, change: (ShotMode) -> Unit) {
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        ShotMode.entries.forEach { mode ->
            val on = mode == selected
            Text(mode.label, Modifier.clip(RoundedCornerShape(Tokens.radiusMd))
                .clickable(enabled = enabled && !on, role = Role.RadioButton) { change(mode) }
                .padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = when { on -> Tokens.onScrim; enabled -> Tokens.onScrim.copy(alpha = .55f); else -> Tokens.onScrim.copy(alpha = .3f) })
        }
    }
}

/** The last photo as a round thumbnail that opens the photo studio. */
@Composable
private fun LastPhoto(uri: android.net.Uri?, open: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val thumb by produceState<android.graphics.Bitmap?>(null, uri) {
        value = uri?.let { withContext(Dispatchers.IO) { runCatching { resolver.loadThumbnail(it, android.util.Size(160, 160), null) }.getOrNull() } }
    }
    Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = .14f))
        .border(2.dp, Color.White.copy(alpha = if (thumb != null) .9f else 0f), CircleShape)
        .clickable(role = Role.Button, onClickLabel = "Open studio", onClick = open)
        .semantics { contentDescription = if (uri != null) "Last photo" else "Open studio" }) {
        if (thumb == null) Icon(Icons.Outlined.Collections, null, Modifier.align(Alignment.Center), tint = Color.White)
        thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Plan, settings, photo studio and pre-flight checks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CameraSheets(session: SessionController, controls: CameraControls, scope: CoroutineScope, env: CameraEnv,
    planShot: (String) -> Unit, submit: (String) -> Unit, setLevel: (LevelMode) -> Unit) {
    val stage = session.state
    val context = LocalContext.current
    SideEffect {
        controls.notice = when {
            session.profile == Profile.SIGN && env.perception.lowHandContrast -> "Use a background that contrasts with your hands"
            controls.ready && !session.spec.isPhoto && !env.device.supervisesVideo && stage == CAPTURE -> "This camera records without live supervision"
            else -> ""
        }
    }
    LaunchedEffect(stage) { if (stage == PREFLIGHT) controls.sheet = CameraSheet.CHECKS }
    if (session.plannerOpen && stage == SETUP) Sheet({ session.showPlanner(false) }) {
        Text("Plan your shot", style = MaterialTheme.typography.titleLarge, color = Tokens.fg)
        Caption("Say or type what you're filming. Solake sets the framing, timer and stop for you.")
        PlanContent(session, controls, planShot)
        if (session.spec.videoStart == VideoStart.THUMB && !session.spec.isPhoto && session.regionToMark == null) {
            PrimaryButton("Arm thumbs-up start", {
                session.showPlanner(false)
                controls.beginVideo(session)
            }, enabled = controls.ready && !controls.busy && !controls.planning)
        }
        OutlineButton(session.regionToMark?.let { "Mark $it in camera" } ?: "Done", { session.showPlanner(false) })
    }
    when (controls.sheet) {
        CameraSheet.CREATIVE -> Sheet({ controls.sheet = null }) { StudioTools(session, controls, env.device) }
        CameraSheet.SETTINGS -> Sheet({ controls.sheet = null }) {
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = Tokens.fg)
            SheetSection("Shot") { ShotOptionsContent(session) }
            SheetSection("Camera level") {
                Caption("How level the phone must be before you record")
                Segmented(LevelMode.entries, session.spec.levelMode,
                    { "${humanize(it.name)} ±${it.toleranceDegrees.toInt()}°" }, setLevel)
            }
            SheetSection("Language") {
                Segmented(Lang.entries, session.language, { if (it == Lang.HI) "हिन्दी" else "English" }, { session.language = it })
            }
            if (session.profile == Profile.TALK) ScriptField(session)
            SheetSection("Voice") { VoiceSettings(controls) { command -> controls.sheet = null; submit(command) } }
            SheetSection("Camera") { CameraTools(session, controls, scope, env) }
            session.archive?.let { SheetSection("Saved sessions") { ArchivePanel(it, session::rankTakes) } }
            OutlineButton("Close settings", { controls.sheet = null })
            GhostButton("Start a new session", {
                controls.clearStart()
                controls.pose = null
                controls.poseStrip = false
                controls.sheet = null
                session.restartCamera(controls.camera?.profile)
            }, enabled = !controls.busy)
        }
        CameraSheet.STUDIO -> Sheet({ controls.sheet = null }) {
            StudioVideoLibrary()
            session.studioPhoto?.let { uri ->
                PhotoStudio(uri, controls, session.language, session.studioSpec)
                // A single photo's cuts are shown in the studio card, with the current edit applied.
                if (session.orientationCuts.size > 2) {
                    SectionHeader("Vertical and horizontal", "${session.orientationCuts.size} saved")
                    session.orientationCuts.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            pair.forEachIndexed { i, cut -> CutPreview(cut, if (i == 0) "9:16" else "16:9", Modifier.weight(if (i == 0) .36f else .64f)) }
                        }
                    }
                }
                if (session.bestPhotos.isNotEmpty()) {
                    SectionHeader("Best of the burst", "${session.bestPhotos.size} picked")
                    session.bestPhotos.forEachIndexed { i, (photo, rank) -> PhotoPreview(photo, "${i + 1}. ${rank.reason}") }
                }
            }
        }
        CameraSheet.CHECKS -> if (stage == PREFLIGHT) Sheet({ controls.sheet = null }) {
            PreflightPanel(context, session, controls, env.preflight, env.portrait) { MicrophoneRoute(context) }
            PrimaryButton("Continue", { controls.sheet = null; session.advance() }, enabled = controls.preflightOk && controls.ready)
        } else controls.sheet = null
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(dismiss, containerColor = Tokens.background, contentColor = Tokens.fg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color.Black.copy(alpha = .4f)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
private fun SheetSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(spacing = 12.dp) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
        content()
    }
}

@Composable
private fun VoiceSettings(controls: CameraControls, submit: (String) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Hands-free voice", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
        BrandSwitch(controls.handsFreeOn) {
            controls.handsFreeOn = it
            context.getSharedPreferences("camera-guidance", android.content.Context.MODE_PRIVATE).edit().putBoolean("hands-free", it).apply()
        }
    }
    Caption(when {
        controls.listening -> "Listening. Release the button to finish."
        controls.preparingVoice -> "Preparing offline voice…"
        controls.handsFree -> "Listening for commands. Say “rehearse”, “check”, “start” or “take three photos”."
        else -> "Hold a volume or headset button to speak a command"
    })
    var command by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(command, { command = it }, Modifier.weight(1f), placeholder = { Text("Type a command") }, singleLine = true,
            shape = RoundedCornerShape(Tokens.radiusLg), colors = fieldColors())
        OutlineButton("Run", { submit(command); command = "" }, enabled = command.isNotBlank(), compact = true)
    }
}

/** Exposure, frame rate and capture modes, plus diagnostics for evaluation runs. */
@Composable
private fun CameraTools(session: SessionController, controls: CameraControls, scope: CoroutineScope, env: CameraEnv) {
    val device = env.device
    val buttons = listOf(
        "EV +1" to CameraCommand.SetExposureSteps(1),
        "Meter centre" to CameraCommand.MeterOn(NormRect(.4f, .4f, .6f, .6f)),
        "30 fps" to CameraCommand.SetFps(30), "60 fps" to CameraCommand.SetFps(60),
        "Low-light boost" to CameraCommand.LowLightBoost(true), "Six photos" to null) +
        (controls.camera?.profile?.modes.orEmpty()).map { humanize(it.name) to CameraCommand.SetMode(it) }
    buttons.chunked(2).forEach { group ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            group.forEach { (label, command) ->
                OutlineButton(label, {
                    cameraAction(controls, scope) {
                        controls.message = if (command == null) "Saved ${session.capturePhotos(device, 6)} photos" else {
                            device.execute(command)
                            if (command is CameraCommand.SetExposureSteps) session.changeSpec(session.spec.copy(lockExposure = true))
                            label
                        }
                    }
                }, Modifier.weight(1f), enabled = controls.ready && !controls.busy, compact = true)
            }
            if (group.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Show tracking overlay", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
        BrandSwitch(env.debug) { env.setDebug(it) }
    }
    if (env.debug) {
        var secondPerson by remember(env.perception) { mutableStateOf(env.perception.logSecondPerson) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Log a second person for evaluation", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            BrandSwitch(secondPerson) { secondPerson = it; env.perception.logSecondPerson = it }
        }
        Caption("Tracking at ${"%.1f".format(env.observationHz)} Hz · camera bind ${device.bindMs} ms")
    }
}

/** One orientation cut, at its own aspect ratio, labelled with it. */
@Composable
internal fun CutPreview(uri: android.net.Uri, label: String, modifier: Modifier) {
    val resolver = LocalContext.current.contentResolver
    val thumb by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { resolver.loadThumbnail(uri, android.util.Size(640, 640), null) }.getOrNull() }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (label == "9:16") 9f / 16 else 16f / 9).clip(RoundedCornerShape(Tokens.radiusMd))
            .background(Tokens.muted)) {
            thumb?.let { Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Caption(label)
    }
}

/** The pose library as a strip of pills over the controls. Picking one draws its outline; Off hides it. */
@Composable
private fun PosePicker(controls: CameraControls) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Off", primary = controls.pose == null) { controls.pose = null }
        com.rehearsecam.perception.PoseGuide.all.forEach { template ->
            Chip(template.name, primary = controls.pose == template.id) {
                controls.pose = template.id
                controls.message = "Match the outline. It shoots when you hold the pose"
            }
        }
    }
}

/** The pose name and how closely the live pose matches it. */
@Composable
private fun PoseScore(session: SessionController, controls: CameraControls, modifier: Modifier) {
    val template = com.rehearsecam.perception.PoseGuide.byId(controls.pose) ?: return
    if (!session.spec.isPhoto) return
    val match = controls.poseMatch
    val matched = (match?.score ?: 0) >= 82
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(if (matched) Tokens.onScrim else Tokens.scrim)
        .padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.AccessibilityNew, null, Modifier.size(16.dp), tint = if (matched) Color.Black else Tokens.onScrim)
        Text(when {
            match == null -> "${template.name} · step into view"
            matched -> "${template.name} · hold it"
            else -> "${template.name} · ${match.score}%"
        }, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = if (matched) Color.Black else Tokens.onScrim)
    }
}
