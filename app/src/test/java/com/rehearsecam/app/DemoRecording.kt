package com.rehearsecam.app

import android.graphics.Bitmap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.contracts.SessionState.*
import com.rehearsecam.engine.DefaultEngine
import com.rehearsecam.harness.synthetic.BodyPose
import com.rehearsecam.harness.synthetic.CameraModel
import com.rehearsecam.harness.synthetic.FrameSpec
import com.rehearsecam.harness.synthetic.Scenario
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlinx.coroutines.CoroutineScope
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Records a whole Dance session as 30 fps frames for the demo video, on the JVM. The screen is the app's own UI
 * (the same composables SessionScreen and CameraPanel use, in the same order) driven by a real [SessionController] and
 * the production [DefaultEngine], with buttons pressed through the UI. CameraX cannot run here, so the camera feed is
 * the stand-in room of the screenshot test and the performer is a synthetic one from the replay harness; every plan,
 * prompt, warning and score on screen is the engine's own output.
 *
 * Opt-in: ./gradlew :app:testDebugUnitTest --tests "*DemoRecording*" -PdemoRecord=<outDir>
 * Writes <outDir>/frames/00000.jpg… and <outDir>/events.json (taps and stage changes, by frame).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class DemoRecording {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    // ---------- the performer ----------
    private val music = AudioObs(rmsDb = -22f, clippedFraction = 0f, labels = mapOf("Music" to 0.8f))
    private val generator = SyntheticGenerator(fps = 30.0, noise = 0.0015)
    private fun wave(t: Double, period: Double) = (1 - cos(2 * PI * t / period)) / 2
    private fun ramp(t: Double, t0: Double, t1: Double) = ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0)
    private fun take(name: String, camera: CameraModel, seconds: Double, script: (Double) -> BodyPose) =
        generator.generate(Scenario(name, "", Profile.DANCE, seconds, camera = camera) { t -> FrameSpec(script(t), audio = music) }).frames

    /** Portrait analysis frames, so the figure is not stretched in the 9:16 viewfinder. */
    private val portrait = 9.0 / 16.0
    /** Where the performer first stands: close enough that raised and outstretched arms leave the frame. */
    private val close = CameraModel(centerX = 0.5, hipY = 0.53, scale = 0.46, aspect = portrait)

    private fun dance(t: Double, x: Double = 0.0) = BodyPose(
        leftArmDeg = 25 + 140 * wave(t, 2.8), rightArmDeg = 25 + 140 * wave(t + 0.5, 2.8),
        leftElbowDeg = 20 * wave(t, 1.4), rightElbowDeg = 20 * wave(t + 0.7, 1.4),
        legSpreadDeg = 5 + 7 * wave(t, 1.4), rootX = x + 0.06 * sin(2 * PI * t / 3.5))

    private val standing = take("stand", close, 8.0) { t -> BodyPose(rootX = 0.03 * sin(2 * PI * t / 4.0)) }
    private val firstRun = take("rehearse", close, 14.0) { t ->
        if (t < 2.0) BodyPose(leftArmDeg = 10 + 80 * ramp(t, 0.4, 0.9), rightArmDeg = 10 + 80 * ramp(t, 0.4, 0.9))
        else dance(t - 2.0)
    }

    /** The performer does what the plan says: steps back and sideways by its distances, and the phone zooms. */
    private class Followed(val verify: List<FrameObs>, val ready: List<FrameObs>, val capture: List<FrameObs>)
    private val followed = HashMap<FramingPlan, Followed>()
    private var lastPlan: FramingPlan? = null
    private fun follow(plan: FramingPlan) = followed.getOrPut(plan) {
        // Pinhole model with the phone's own optics: the frame's long side spans sensorWidth / focalLength per metre.
        val spread = device.sensorWidthMm.toDouble() / device.focalLengthMm
        val distance = 1 / (close.scale * spread)
        val g = distance / (distance + plan.stepBackM) * plan.zoom
        val cam = close.copy(centerX = 0.5 + (close.centerX - 0.5) * g, hipY = 0.5 + (close.hipY - 0.5) * g,
            scale = close.scale * g, zoomRatio = plan.zoom)
        // The plan speaks in the performer's own left and right; facing the rear camera, that is mirrored in the image.
        val dx = -plan.shiftRightM.toDouble()
        println("follow plan zoom=${plan.zoom} back=${plan.stepBackM} right=${plan.shiftRightM} say=${plan.utterances.map { it.text }}")
        Followed(
            take("verify", cam, 14.0) { t -> dance(t, dx) },
            take("armed", cam, 8.0) { t -> BodyPose(rootX = dx + 0.02 * sin(2 * PI * t / 4.0)) },
            // The take: a side step at 4.5 s carries the left hand out through the right edge, then back.
            take("capture", cam, 16.0) { t -> dance(t, dx + 0.55 * (ramp(t, 4.4, 5.0) - ramp(t, 6.0, 6.6))) },
        )
    }

    private var phase: List<FrameObs>? = null
    private var phaseStart = 0

    // ---------- the screen ----------
    private val session = SessionController(DefaultEngine())
    /** The replay harness's stand-in phone, which its synthetic camera model is built around. */
    private val device = com.rehearsecam.harness.Defaults.device
    private var observation by mutableStateOf<FrameObs?>(null)
    private var countdown by mutableIntStateOf(0)
    private var checksDone by mutableIntStateOf(0)
    private lateinit var scroll: ScrollState
    private lateinit var scope: CoroutineScope
    private lateinit var controls: CameraControls

    private var frameNo = 0
    private val events = mutableListOf<String>()

    @Composable
    private fun Screen() {
        scroll = rememberScrollState()
        scope = rememberCoroutineScope()
        controls = remember { CameraControls(scope) }
        val stage = session.state
        Surface(Modifier.fillMaxSize(), color = Tokens.background) {
            Column(Modifier.verticalScroll(scroll).padding(horizontal = Tokens.gutter, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppHeader {
                    if (stage == IDLE) Segmented(Lang.entries, session.language, { if (it == Lang.HI) "हिन्दी" else "English" },
                        { session.language = it }, Modifier.width(150.dp), height = 38.dp)
                    else if (stage != CAPTURE) OutlineButton("End session", {}, compact = true)
                }
                if (stage == IDLE) {
                    HomeContent(session, "") { session.setLevelMode(it) }
                    PrimaryButton("Prepare shot", session::advance, icon = arrowIcon)
                    Disclosure("Saved sessions", false, {}, icon = Icons.Outlined.History) {}
                    return@Column
                }
                Breadcrumb(listOf("Home", profileName(session.profile), stepName(stage)))
                StepCard("${profileName(session.profile)} session", stage)
                if (stage == REVIEW) session.report?.let { ReviewPanel(session, it, null) }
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
                                ARMED -> startCountdown()
                                CAPTURE -> { controls.message = "Take saved"; session.advance() }
                                else -> {
                                    val before = session.plan
                                    session.advance()
                                    // CameraPanel shows each new plan's spoken instructions as a notice.
                                    if (stage == REHEARSAL) controls.message = session.plan?.takeIf { it !== before && session.state == REHEARSAL }
                                        ?.utterances?.joinToString(" ") { it.text } ?: ""
                                }
                            }
                        },
                        enabled = countdown == 0 && (stage != PREFLIGHT || checksDone >= 3),
                        danger = stage in listOf(ARMED, CAPTURE),
                        icon = when (stage) {
                            ARMED -> Icons.Outlined.FiberManualRecord
                            CAPTURE -> Icons.Outlined.StopCircle
                            REVIEW -> Icons.Outlined.Replay
                            else -> arrowIcon
                        })
                }
                if (stage == REVIEW) primary() else {
                    Viewfinder(915.dp * .56f, true, false, session.prompt, false,
                        if (stage == CAPTURE) session.recordedMs else null, countdown, false) {
                        Room()
                        LandmarkOverlay(observation, session.decision)
                    }
                    if (stage == PREFLIGHT) Preflight()
                    if (controls.message.isNotBlank()) Notice(controls.message)
                    primary()
                    if (stage in listOf(PREFLIGHT, SETUP)) LevelCard(session) { session.setLevelMode(it) }
                    if (stage == SETUP) ShotOptions(session)
                    if (stage != CAPTURE) Disclosure("Camera controls", false, {}, icon = Icons.Outlined.Tune) {}
                }
                InputPanel(controls, session.language, stage, {}, {})
            }
        }
    }

    /** The stand-in for the camera feed: a dim room. */
    @Composable
    private fun BoxScope.Room() {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF454B54), Color(0xFF2A2E35), Color(0xFF1C1F24)))))
        Box(Modifier.fillMaxWidth().fillMaxHeight(.3f).align(androidx.compose.ui.Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color(0xFF30343B), Color(0xFF26292F)))))
    }

    /** The pre-flight grid as PreflightPanel shows it while its measurements settle. */
    @Composable
    private fun Preflight() = GlassCard(spacing = 12.dp) {
        val i = Icons.Outlined
        val checks = listOf(
            Triple(i.BatteryChargingFull, "Battery", "86%") to true, Triple(i.SdStorage, "Storage", "1840 s ready") to true,
            Triple(i.DoNotDisturbOn, "Do not disturb", "On") to true, Triple(i.ScreenRotation, "Orientation", "Portrait") to true,
            Triple(i.PanTool, "Stability", if (checksDone >= 1) "Steady" else "Measuring") to (checksDone >= 1).takeIf { it },
            Triple(i.Straighten, "Level", if (checksDone >= 2) "Within ±8°" else "Measuring") to (checksDone >= 2).takeIf { it },
            Triple(i.CameraAlt, "Lens", if (checksDone >= 3) "Clear" else "Checking") to (checksDone >= 3).takeIf { it },
        )
        SectionHeader("Pre-flight checks", "${checks.count { it.second == true }} of ${checks.size} ready")
        checks.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (c, ok) -> StatTile(c.first, c.second, c.third, Modifier.weight(1f), if (ok == true) Tone.SUCCESS else Tone.NEUTRAL) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    private fun startCountdown() { countdown = 3; countdownFrames = 0 }
    private var countdownFrames = 0

    // ---------- recording ----------
    private lateinit var dir: File

    private fun performerFrame(stage: SessionState): FrameObs {
        session.plan?.let { lastPlan = it }
        val plan = lastPlan
        val next = when {
            stage == REHEARSAL && session.plan == null -> firstRun
            plan == null -> standing
            stage == REHEARSAL -> follow(plan).verify
            stage == ARMED -> follow(plan).ready
            stage == CAPTURE -> follow(plan).capture
            else -> standing
        }
        if (next !== phase) { phase = next; phaseStart = frameNo }
        val synthetic = next[(frameNo - phaseStart).coerceAtLeast(0) % next.size]
        return synthetic.copy(tNanos = frameNo * 33_333_333L)
    }

    /** Advances one video frame: feeds the camera, ticks the countdown and the take clock, draws and saves. */
    private fun step() {
        val stage = session.state
        if (stage in listOf(PREFLIGHT, SETUP, REHEARSAL, ARMED, CAPTURE)) {
            val frame = performerFrame(stage)
            rule.runOnUiThread { observation = frame; session.observe(frame) }
        }
        if (countdown > 0) {
            countdownFrames++
            if (countdownFrames % 30 == 0) rule.runOnUiThread {
                countdown--
                if (countdown == 0) session.startTake(true)
            }
        }
        if (stage == CAPTURE) rule.runOnUiThread { session.videoProgress(session.recordedMs + 33, 1L shl 20) }
        rule.mainClock.advanceTimeBy(if (frameNo % 3 == 0) 34 else 33)
        val view = rule.activity.window.decorView
        val w = 900
        val k = w.toFloat() / view.width
        val image = canvasImage ?: Bitmap.createBitmap(w, (view.height * k).toInt(), Bitmap.Config.ARGB_8888).also { canvasImage = it }
        image.eraseColor(android.graphics.Color.WHITE)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(image).apply { scale(k, k) }) }
        File(dir, "frames/%05d.jpg".format(frameNo)).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        if (session.prompt != lastPrompt) { lastPrompt = session.prompt; events += event("prompt", lastPrompt) }
        if (controls.message != lastMessage) { lastMessage = controls.message; events += event("message", lastMessage) }
        if (stage != session.state) events += """{"frame":$frameNo,"type":"stage","name":"${session.state}"}"""
        frameNo++
    }

    private var canvasImage: Bitmap? = null
    private var lastPrompt = ""
    private var lastMessage = ""
    private fun event(type: String, text: String) =
        """{"frame":$frameNo,"type":"$type","text":"${text.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""

    private fun hold(seconds: Double) = repeat((seconds * 30).toInt()) { step() }

    /** Scrolls so the node with [label] is comfortably on screen, animating like a finger would. */
    private fun reveal(label: String) {
        val node = rule.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode()
        val viewport = rule.activity.window.decorView.height.toFloat()
        // boundsInRoot is clipped to the screen; the layout position is not.
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        val delta = when {
            bottom > viewport - 140 -> bottom - viewport + 260
            top < 80 -> top - 200
            else -> 0f
        }.coerceIn(-scroll.value.toFloat(), (scroll.maxValue - scroll.value).toFloat())
        if (delta != 0f) glide(delta, 0.7)
    }

    /** Scrolls by [delta] px over [seconds], eased, one video frame at a time. */
    private fun glide(delta: Float, seconds: Double) {
        val n = (seconds * 30).toInt()
        var done = 0f
        for (k in 1..n) {
            val x = k.toFloat() / n
            val target = delta * (if (x < .5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2)
            val d = target - done
            done = target
            rule.runOnUiThread { scroll.dispatchRawDelta(d) }
            step()
        }
    }

    private fun tap(label: String) {
        reveal(label)
        val node = rule.onNode(hasText(label) and hasClickAction())
        val b = node.fetchSemanticsNode().boundsInRoot
        val root = rule.activity.window.decorView
        events += """{"frame":$frameNo,"type":"tap","x":${b.center.x / root.width},"y":${b.center.y / root.height},"label":"$label"}"""
        hold(0.25)
        node.performClick()
        // The clock is paused: the click lands on the next frames.
        hold(0.2)
    }

    private fun toTop() { if (scroll.value > 0) glide(-scroll.value.toFloat(), 0.5) }

    @Test fun record() {
        val out = System.getProperty("demo.record").orEmpty()
        assumeTrue("Pass -PdemoRecord=<dir> to record the demo", out.isNotEmpty())
        dir = File(out).apply { File(this, "frames").mkdirs() }
        rule.mainClock.autoAdvance = false
        session.configure(device)
        rule.setContent { RehearseTheme(dark = false) { Screen() } }

        hold(1.6)
        tap("Sign"); hold(0.9)
        tap("Dance"); hold(1.0)
        // Shot options → Orientation: Portrait (the viewfinder here is portrait).
        rule.runOnUiThread { session.changeSpec(session.spec.copy(landscape = false)) }
        tap("Prepare shot")
        hold(0.2); toTop(); hold(1.2)
        repeat(3) { hold(0.7); rule.runOnUiThread { checksDone++ } }
        hold(1.2)
        tap("Continue to setup")
        hold(0.2); toTop(); hold(2.4)
        tap("Rehearse")
        hold(0.2); toTop(); hold(6.5)
        tap("Plan framing")
        hold(4.2)
        repeat(3) {
            if (session.state == REHEARSAL) { tap("Verify new rehearsal"); hold(1.6) }
            if (session.state == REHEARSAL) hold(3.5)
        }
        toTop(); hold(1.8)
        tap("Start take")
        hold(3.4); toTop()
        hold(10.5)
        tap("Stop take")
        hold(0.2); toTop(); hold(2.5)
        repeat(4) { glide(900f, 0.9); hold(1.1) }
        hold(1.0)
        File(dir, "events.json").writeText("[\n" + events.joinToString(",\n") + "\n]\n")
        File(dir, "summary.txt").writeText(buildString {
            appendLine("frames=$frameNo")
            appendLine("state=${session.state}")
            appendLine("plan=$lastPlan")
            appendLine("report=${session.report}")
        })
    }
}
