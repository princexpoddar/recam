package com.rehearsecam.app

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.rehearsecam.perception.ThermalPolicy
import kotlinx.coroutines.delay

@Composable
internal fun thermalPolicy(context: Context, showProfiler: Boolean): ThermalPolicy {
    val pm = remember(context) { context.getSystemService(PowerManager::class.java) }
    var level by remember { mutableIntStateOf(pm.currentThermalStatus) }
    var forced by remember { mutableStateOf<Int?>(null) }
    var headroom by remember { mutableStateOf<Float?>(null) }
    var battery by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(pm) {
        val listener = PowerManager.OnThermalStatusChangedListener { level = it }
        pm.addThermalStatusListener(context.mainExecutor,listener)
        onDispose { pm.removeThermalStatusListener(listener) }
    }
    LaunchedEffect(pm) {
        while (true) {
            if (Build.VERSION.SDK_INT >= 30) headroom = pm.getThermalHeadroom(0).takeIf { it.isFinite() }
            battery = systemChecks(context).battery
            android.util.Log.i("RehearseCamMetrics","thermal=$level battery=$battery headroom=$headroom")
            delay(10_000)
        }
    }
    val policy = ThermalPolicy.fromStatus(maxOf(level,forced ?: 0))
    if (showProfiler) {
        Text("Thermal status $level · ${policy.name} · analysis ceiling ${policy.maxHz} Hz")
        Text("Battery ${battery ?: "unknown"}% · thermal headroom ${headroom ?: "unavailable"}")
        val debug = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debug) {
            val labels = listOf("Light","Moderate","Severe","Critical")
            TextButton(onClick = { forced = if ((forced ?: 0) >= 4) null else (forced ?: 0)+1 }) {
                Text("Simulated level: ${forced?.let { labels[it-1] } ?: "off"}")
            }
        }
    }
    return policy
}
