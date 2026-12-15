package com.rehearsecam.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
 * Renders the main screens on the JVM, in light and dark, so the design can be checked without a phone. Writes PNGs
 * to app/build/screenshots. The camera feed is a stand-in: CameraX does not run under Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun shoot(name: String, dark: Boolean, content: @Composable ColumnScope.() -> Unit) {
        rule.setContent {
            RehearseTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = Tokens.background) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Tokens.gutter, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
                }
            }
        }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(image)) }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name-${if (dark) "dark" else "light"}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A dim room with a tracked figure, standing in for the camera feed. */
    @Composable
    private fun BoxScope.feed() {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A3F47), Color(0xFF1E2126)))))
        Canvas(Modifier.fillMaxSize()) {
            val c = Color(0xFFFB923C)
            fun p(x: Float, y: Float) = Offset(x * size.width, y * size.height)
            fun bone(a: Pair<Float, Float>, b: Pair<Float, Float>) =
                drawLine(c, p(a.first, a.second), p(b.first, b.second), 9f, cap = StrokeCap.Round)
            drawCircle(Color(0xFF9AA3AD), size.width * .07f, p(.5f, .2f))
            val ls = .38f to .3f; val rs = .62f to .3f; val lh = .43f to .55f; val rh = .57f to .55f
            bone(ls, rs); bone(ls, lh); bone(rs, rh); bone(lh, rh)
            bone(ls, .28f to .48f); bone(rs, .72f to .48f); bone(lh, .41f to .83f); bone(rh, .59f to .83f)
            drawRect(Color.White.copy(alpha = .5f), p(.12f, .08f), androidx.compose.ui.geometry.Size(size.width * .76f, size.height * .84f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
        }
    }

    private fun home(dark: Boolean) {
        val session = SessionController(FakeEngine())
        shoot("01-home", dark) {
            AppHeader { Segmented(Lang.entries, Lang.EN, { if (it == Lang.HI) "हिन्दी" else "English" }, {}, Modifier.width(150.dp), height = 38.dp) }
            HomeContent(session, "") {}
            PrimaryButton("Prepare shot", {}, icon = arrowIcon)
            Disclosure("Saved sessions", false, {}, icon = Icons.Outlined.History) {}
        }
    }

    private fun session(name: String, dark: Boolean, stage: SessionState, content: @Composable ColumnScope.() -> Unit) =
        shoot(name, dark) {
            AppHeader { if (stage != SessionState.CAPTURE) OutlineButton("End session", {}, compact = true) }
            Breadcrumb(listOf("Home", "Dance", stepName(stage)))
            StepCard("Dance session", stage)
            content()
        }

    private fun preflight(dark: Boolean) = session("02-preflight", dark, SessionState.PREFLIGHT) {
        Viewfinder(440.dp, true, false, "", false, null, 0, false) { feed() }
        GlassCard(spacing = 12.dp) {
            SectionHeader("Pre-flight checks", "5 of 7 ready")
            val i = Icons.Outlined
            listOf(
                listOf(Triple(i.BatteryChargingFull, "Battery", "84%") to Tone.SUCCESS, Triple(i.SdStorage, "Storage", "60 s ready") to Tone.SUCCESS),
                listOf(Triple(i.DoNotDisturbOn, "Do not disturb", "Off") to Tone.WARNING, Triple(i.ScreenRotation, "Orientation", "Portrait") to Tone.SUCCESS),
                listOf(Triple(i.PanTool, "Stability", "Steady") to Tone.SUCCESS, Triple(i.Straighten, "Level", "Measuring") to Tone.NEUTRAL),
            ).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (t, tone) -> StatTile(t.first, t.second, t.third, Modifier.weight(1f), tone) }
                }
            }
            Notice("Turn on Do Not Disturb to avoid interruptions.", tone = Tone.WARNING)
        }
        PrimaryButton("Continue to setup", {}, enabled = false, icon = arrowIcon)
    }

    private fun rehearsal(dark: Boolean) = session("03-rehearsal", dark, SessionState.REHEARSAL) {
        Viewfinder(440.dp, true, false, "Zooming out. Step back about 0.6 metres.", false, null, 0, false) { feed() }
        PrimaryButton("Verify new rehearsal", {}, icon = arrowIcon)
        Disclosure("Camera controls", true, {}, icon = Icons.Outlined.Tune) {
            OutlineButton("Switch camera", {}, Modifier.fillMaxWidth(), icon = Icons.Outlined.Cameraswitch)
            listOf("1×" to "2×", "EV +1" to "Meter centre").forEach { (a, b) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineButton(a, {}, Modifier.weight(1f), compact = true)
                    OutlineButton(b, {}, Modifier.weight(1f), compact = true)
                }
            }
            Caption("Tracking at 14.8 Hz")
        }
    }

    private fun capture(dark: Boolean) = session("04-capture", dark, SessionState.CAPTURE) {
        Viewfinder(440.dp, true, false, "Left hand is leaving the frame", false, 12_400, 0, false) { feed() }
        Notice("Audio is very quiet. Move the phone closer.", tone = Tone.WARNING, icon = Icons.Outlined.MicOff)
        PrimaryButton("Stop take", {}, danger = true, icon = Icons.Outlined.StopCircle)
    }

    private fun review(dark: Boolean) {
        val session = SessionController(FakeEngine())
        val report = TakeReport(
            mapOf("compliance" to .91f, "exposure" to .84f, "audio" to .62f, "steadiness" to .97f, "quality" to .45f),
            listOf(Issue(4_200, 5_100, "LIMB_OUT", "left_hand", Priority.GUIDANCE),
                Issue(18_000, 21_000, "LIGHT_DRIFT", null, Priority.GUIDANCE),
                Issue(41_500, 43_000, "SUBJECT_LOST", null, Priority.CRITICAL)),
            true, "Good take. Re-record 0:04 to 0:06 for the left hand.", 0, 62_000, .86f)
        session("06-review", dark, SessionState.REVIEW) {
            ReviewPanel(session, report) { null }
            PrimaryButton("Another take", {}, icon = Icons.Outlined.Replay)
        }
    }

    @Test fun homeLight() = home(false)
    @Test fun homeDark() = home(true)
    @Test fun preflightLight() = preflight(false)
    @Test fun preflightDark() = preflight(true)
    @Test fun rehearsalLight() = rehearsal(false)
    @Test fun rehearsalDark() = rehearsal(true)
    @Test fun captureLight() = capture(false)
    @Test fun captureDark() = capture(true)
    @Test fun countdown() = session("05-countdown", false, SessionState.ARMED) {
        Viewfinder(440.dp, true, false, "", false, null, 3, false) { feed() }
        PrimaryButton("Start take", {}, enabled = false, danger = true)
    }
    @Test fun reviewLight() = review(false)
    @Test fun reviewDark() = review(true)

    @Test fun icon() = shoot("00-icon", false) {
        Box(Modifier.size(216.dp).clip(androidx.compose.foundation.shape.CircleShape)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_background), null,
                Modifier.fillMaxSize())
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null,
                Modifier.fillMaxSize())
        }
    }
}
