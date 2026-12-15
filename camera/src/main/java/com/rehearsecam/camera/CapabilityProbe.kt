package com.rehearsecam.camera

import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import com.rehearsecam.contracts.*

internal val extensionIds = mapOf(CaptureMode.AUTO to ExtensionMode.AUTO, CaptureMode.NIGHT to ExtensionMode.NIGHT,
    CaptureMode.HDR to ExtensionMode.HDR, CaptureMode.BOKEH to ExtensionMode.BOKEH)

@OptIn(ExperimentalCamera2Interop::class)
internal fun readProfile(info: CameraInfo, selector: CameraSelector, extensions: ExtensionsManager?,
    analysisWidth: Int): DeviceProfile {
    val zoom = requireNotNull(info.zoomState.value)
    val exposure = info.exposureState
    val camera2 = Camera2CameraInfo.from(info)
    val focal = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
    val sensor = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    val modes = extensionIds.filterValues { extensions?.isExtensionAvailable(selector, it) == true }.keys + CaptureMode.NONE
    return DeviceProfile(zoom.minZoomRatio, zoom.maxZoomRatio, focal ?: 0f, sensor?.width ?: 0f, analysisWidth,
        exposure.exposureCompensationStep.toFloat(), exposure.exposureCompensationRange.lower,
        exposure.exposureCompensationRange.upper, modes, info.supportedFrameRateRanges.any { it.contains(60) })
}
