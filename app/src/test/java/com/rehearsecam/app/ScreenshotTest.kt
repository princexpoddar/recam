package com.rehearsecam.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the main screens on the JVM so the design can be checked without a phone. Writes PNGs to
 * app/build/screenshots. The camera feed is a stand-in: CameraX does not run under Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shoot(name: String, content: @Composable ColumnScope.() -> Unit) {
        rule.setContent {
            RehearseTheme {
                Surface(Modifier.fillMaxSize(), color = Tokens.paper) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Tokens.gutter, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
                }
            }
        }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(image)) }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A dim room with a figure, standing in for the camera feed. */
    @Composable
    private fun BoxScope.feed() {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A3F47), Color(0xFF23262B)))))
        Canvas(Modifier.fillMaxSize()) {
            val c = Color(0xFF7DD3A8)
            fun p(x: Float, y: Float) = Offset(x * size.width, y * size.height)
            drawCircle(Color(0xFF9AA3AD), size.width * .07f, p(.5f, .2f))
            listOf(.38f to .3f, .62f to .3f, .42f to .55f, .58f to .55f).let { (ls, rs, lh, rh) ->
                drawLine(c, p(ls.first, ls.second), p(rs.first, rs.second), 5f)
                drawLine(c, p(ls.first, ls.second), p(lh.first, lh.second), 5f)
                drawLine(c, p(rs.first, rs.second), p(rh.first, rh.second), 5f)
                drawLine(c, p(lh.first, lh.second), p(rh.first, rh.second), 5f)
                drawLine(c, p(ls.first, ls.second), p(.28f, .48f), 5f)
                drawLine(c, p(rs.first, rs.second), p(.72f, .48f), 5f)
                drawLine(c, p(lh.first, lh.second), p(.4f, .82f), 5f)
                drawLine(c, p(rh.first, rh.second), p(.6f, .82f), 5f)
            }
        }
    }

    @Test fun home() {
        val session = SessionController(FakeEngine())
        shoot("01-home") {
            TopBar { Segmented(Lang.entries, Lang.EN, { if (it == Lang.HI) "हिन्दी" else "English" }, {}, Modifier.width(184.dp)) }
            HomeContent(session, "") {}
            PrimaryButton("Prepare shot", {})
            Disclosure("Saved sessions", false, {}) {}
        }
    }

    @Test fun preflight() = shoot("02-preflight") {
        TopBar { QuietButton("End session", {}) }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Dance"); StepTrack(SessionState.PREFLIGHT) }
        Viewfinder(470.dp, true, false, "", false, null, 0, false) { feed() }
        Panel {
            CheckRow("Battery 84%", true)
            CheckRow("Storage ready for a 60-second take", true)
            CheckRow("Turn on Do Not Disturb to avoid interruptions", false)
            CheckRow("Orientation matches the shot", true)
            CheckRow("Phone steady", true)
            CheckRow("Measuring level", null)
            CheckRow("Checking the lens", null)
        }
        PrimaryButton("Continue to setup", {}, enabled = false)
        Section("Camera level") { Segmented(LevelMode.entries, LevelMode.RELAXED, { "${humanize(it.name)} ±${it.toleranceDegrees.toInt()}°" }, {}) }
        Disclosure("Camera controls", false, {}) {}
        Disclosure("Voice and text commands", false, {}) {}
    }

    @Test fun rehearsal() = shoot("03-rehearsal") {
        TopBar { QuietButton("End session", {}) }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Dance"); StepTrack(SessionState.REHEARSAL) }
        Viewfinder(470.dp, true, false, "Zooming out. Step back about 0.6 metres.", false, null, 0, false) { feed() }
        PrimaryButton("Verify new rehearsal", {})
        Disclosure("Camera controls", true, {}) {
            SecondaryButton("Switch camera", {}, Modifier.fillMaxWidth())
            listOf("1×" to "2×", "EV +1" to "Meter centre", "30 fps" to "60 fps").forEach { (a, b) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(a, {}, Modifier.weight(1f), compact = true)
                    SecondaryButton(b, {}, Modifier.weight(1f), compact = true)
                }
            }
            Caption("Tracking at 14.8 Hz")
        }
    }

    @Test fun capture() = shoot("04-capture") {
        TopBar {}
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Dance"); StepTrack(SessionState.CAPTURE) }
        Viewfinder(470.dp, true, false, "Left hand is leaving the frame", false, 12_400, 0, false) { feed() }
        Notice("Audio is very quiet. Move the phone closer or check the microphone.", warning = true)
        PrimaryButton("Stop take", {}, danger = true)
    }

    @Test fun countdown() = shoot("05-countdown") {
        TopBar { QuietButton("End session", {}) }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Talk"); StepTrack(SessionState.ARMED) }
        Viewfinder(470.dp, true, false, "", false, null, 3, false) { feed() }
        PrimaryButton("Start take", {}, enabled = false, danger = true)
    }

    @Test fun review() {
        val session = SessionController(FakeEngine())
        val report = TakeReport(
            mapOf("compliance" to .91f, "exposure" to .84f, "audio" to .62f, "steadiness" to .97f, "quality" to .45f),
            listOf(Issue(4_200, 5_100, "LIMB_OUT", "left_hand", Priority.GUIDANCE),
                Issue(18_000, 21_000, "LIGHT_DRIFT", null, Priority.GUIDANCE),
                Issue(41_500, 43_000, "SUBJECT_LOST", null, Priority.CRITICAL)),
            true, "Good take. Re-record 0:04 to 0:06 for the left hand.", 0, 62_000, .86f)
        shoot("06-review") {
            TopBar { QuietButton("End session", {}) }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Heading("Dance"); StepTrack(SessionState.REVIEW) }
            ReviewPanel(session, report) { null }
            PrimaryButton("Another take", {})
        }
    }

    @Test fun icon() = shoot("00-icon") {
        Box(Modifier.size(216.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Tokens.paper2)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null,
                Modifier.fillMaxSize())
        }
    }
}
