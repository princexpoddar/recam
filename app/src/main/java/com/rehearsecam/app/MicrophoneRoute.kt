package com.rehearsecam.app

import androidx.compose.material.icons.outlined.*
import android.content.Context
import android.media.*
import com.rehearsecam.app.ui.Notice
import com.rehearsecam.app.ui.Tone
import androidx.compose.runtime.*

@Composable
internal fun MicrophoneRoute(context: Context) {
    val manager = remember(context) { context.getSystemService(AudioManager::class.java) }
    var names by remember { mutableStateOf(emptyList<String>()) }
    DisposableEffect(manager) {
        fun refresh() {
            val types = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
            names = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in types }
                .map { it.productName.toString() }.distinct()
        }
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(devices: Array<AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(devices: Array<AudioDeviceInfo>) = refresh()
        }
        refresh()
        manager.registerAudioDeviceCallback(callback,android.os.Handler(android.os.Looper.getMainLooper()))
        onDispose { manager.unregisterAudioDeviceCallback(callback) }
    }
    if (names.isNotEmpty()) Notice("External microphone: ${names.joinToString()}", tone = Tone.SUCCESS,
        icon = androidx.compose.material.icons.Icons.Outlined.Mic)
}
