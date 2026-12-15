package com.rehearsecam.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.material3.Text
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
    fun update(frame: FrameObs, contrast: Float, levelMode: com.rehearsecam.contracts.LevelMode) {
        samples.addLast(frame)
        while (samples.isNotEmpty() && frame.tNanos-samples.first().tNanos > 1_200_000_000) samples.removeFirst()
        if (samples.size < 3 || frame.tNanos-samples.first().tNanos < 800_000_000) return
        val stable = samples.none { it.imu.shock || it.imu.gyroMag > .09f }
        val level = abs(frame.imu.rollDeg) <= levelMode.toleranceDegrees
        val smudge = frame.luma.global in .3f.. .8f && contrast < .08f && frame.sharpness < 20
        status = listOf(if (stable) "Phone steady" else "Steady the phone",
            if (level) "Phone level" else "Level the phone",
            if (smudge) "Low contrast and sharpness. Check the lens." else "Lens check passed").joinToString(" · ")
    }
}

@Composable
internal fun PreflightPanel(context: Context, session: SessionController, controls: CameraControls,
    window: PreflightWindow, portrait: Boolean) {
    var system by remember { mutableStateOf(systemChecks(context)) }
    LaunchedEffect(context) {
        while (true) { system = systemChecks(context); kotlinx.coroutines.delay(1500) }
    }
    val enoughBattery = system.charging || (system.battery ?: 0) >= 20
    // HD baseline: 8 Mbit/s video plus 128 kbit/s audio, with 50% storage headroom.
    val seconds = session.spec.durationS ?: 60
    val required = 8_128_000L * seconds / 8 * 3 / 2
    val enoughStorage = system.freeBytes >= required
    SideEffect { controls.preflightOk = enoughBattery && enoughStorage }
    Text("Battery ${system.battery ?: "unknown"}% · " + if (system.charging) "charging" else if (enoughBattery) "ready" else "charge to 20%")
    Text(if (enoughStorage) "Storage ready for a $seconds-second take" else "Free ${required / 1_000_000} MB for this take")
    Text(if (!system.dndAccess) "Do Not Disturb access unavailable" else if (system.dndOn) "Do Not Disturb enabled" else "Do Not Disturb is off")
    Text(if (session.spec.landscape == portrait) "Rotate to ${if (portrait) "landscape" else "portrait"} for this shot" else "Orientation ready")
    Text(window.status)
}
