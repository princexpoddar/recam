package com.rehearsecam.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import androidx.compose.runtime.*
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Profile
import kotlin.math.abs

internal data class PowerStorage(val battery: Int?, val charging: Boolean, val freeBytes: Long,
    val dndAccess: Boolean, val dndOn: Boolean)

internal fun systemChecks(context: Context): PowerStorage {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val raw = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1) ?: -1
    val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) ?: 0
    val notifications = context.getSystemService(NotificationManager::class.java)
    val access = notifications.isNotificationPolicyAccessGranted
    return PowerStorage(if (raw >= 0 && scale > 0) 100*raw/scale else null, plugged != 0,
        StatFs(Environment.getExternalStorageDirectory().absolutePath).availableBytes, access,
        access && notifications.currentInterruptionFilter in listOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_NONE, NotificationManager.INTERRUPTION_FILTER_ALARMS))
}

internal class PreflightWindow {
    private val samples = ArrayDeque<FrameObs>()
    var status by mutableStateOf("Waiting for camera measurements")
        private set
    /** Null until a second of motion data has arrived. */
    var stable by mutableStateOf<Boolean?>(null)
        private set
    var level by mutableStateOf<Boolean?>(null)
        private set
    var lensClean by mutableStateOf<Boolean?>(null)
        private set
    fun update(frame: FrameObs, contrast: Float, levelMode: com.rehearsecam.contracts.LevelMode) {
        samples.addLast(frame)
        while (samples.isNotEmpty() && frame.tNanos-samples.first().tNanos > 1_200_000_000) samples.removeFirst()
        if (samples.size < 3 || frame.tNanos-samples.first().tNanos < 800_000_000) return
        val stable = samples.none { it.imu.shock || it.imu.gyroMag > .09f }
        val level = abs(frame.imu.rollDeg) <= levelMode.toleranceDegrees
        val smudge = frame.luma.global in .3f.. .8f && contrast < .08f && frame.sharpness < 20
        this.stable = stable; this.level = level; lensClean = !smudge
        status = listOf(if (stable) "Phone steady" else "Steady the phone",
            if (level) "Phone level" else "Level the phone",
            if (smudge) "Low contrast and sharpness. Check the lens." else "Lens check passed").joinToString(" · ")
    }
}

/** One pre-flight check: a tile value and, when it fails, the instruction to fix it. */
internal data class Check(val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val value: String,
    val ok: Boolean?, val fix: String? = null)

@Composable
internal fun PreflightPanel(context: Context, session: SessionController, controls: CameraControls,
    window: PreflightWindow, portrait: Boolean, extra: @Composable () -> Unit = {}) {
    var system by remember { mutableStateOf(systemChecks(context)) }
    LaunchedEffect(context) {
        while (true) { system = systemChecks(context); kotlinx.coroutines.delay(1500) }
    }
    val enoughBattery = system.charging || (system.battery ?: 0) >= 20
    // HD baseline: 8 Mbit/s video plus 128 kbit/s audio, with 50% storage headroom.
    val seconds = session.spec.stopAfterSeconds?.takeIf { !session.spec.isPhoto && session.spec.videoStop == com.rehearsecam.contracts.VideoStop.TIMED }
        ?: session.spec.durationS ?: 60
    val required = 8_128_000L * seconds / 8 * 3 / 2
    val enoughStorage = system.freeBytes >= required
    SideEffect { controls.preflightOk = enoughBattery && enoughStorage }
    val oriented = session.spec.landscape != portrait
    val tolerance = session.spec.levelMode.toleranceDegrees.toInt()
    val checks = listOf(
        Check(Icons.Outlined.BatteryChargingFull, "Battery",
            system.battery?.let { "$it%" + if (system.charging) ", charging" else "" } ?: "Unknown",
            enoughBattery, "Charge to at least 20% before filming."),
        Check(Icons.Outlined.SdStorage, "Storage", if (enoughStorage) "$seconds s ready" else "${required / 1_000_000} MB short",
            enoughStorage, "Free ${required / 1_000_000} MB for this take."),
        Check(Icons.Outlined.DoNotDisturbOn, "Do not disturb",
            if (!system.dndAccess) "No access" else if (system.dndOn) "On" else "Off",
            system.dndOn, "Turn on Do Not Disturb to avoid interruptions."),
        Check(Icons.Outlined.ScreenRotation, "Orientation", if (portrait) "Portrait" else "Landscape",
            oriented, "Rotate to ${if (portrait) "landscape" else "portrait"} for this shot."),
        Check(Icons.Outlined.PanTool, "Stability", when (window.stable) { null -> "Measuring"; true -> "Steady"; false -> "Moving" },
            window.stable, "Steady the phone on a stand or a surface."),
        Check(Icons.Outlined.Straighten, "Level", when (window.level) { null -> "Measuring"; true -> "Within ±$tolerance°"; false -> "Tilted" },
            window.level, "Level the phone, within ±$tolerance°."),
        Check(Icons.Outlined.CameraAlt, "Lens", when (window.lensClean) { null -> "Checking"; true -> "Clear"; false -> "Smudged" },
            window.lensClean, "Low contrast and sharpness. Wipe the lens."),
    )
    GlassCard(spacing = 12.dp) {
        SectionHeader("Pre-flight checks", "${checks.count { it.ok == true }} of ${checks.size} ready")
        checks.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c ->
                    StatTile(c.icon, c.label, c.value, Modifier.weight(1f),
                        tone = when (c.ok) { true -> Tone.SUCCESS; false -> Tone.WARNING; null -> Tone.NEUTRAL })
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        checks.firstOrNull { it.ok == false }?.fix?.let { Notice(it, tone = Tone.WARNING) }
        extra()
    }
}
