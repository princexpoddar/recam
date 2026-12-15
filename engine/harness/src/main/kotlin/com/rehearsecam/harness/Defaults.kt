package com.rehearsecam.harness

import com.rehearsecam.contracts.CaptureMode
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec

/** Stand-in values for replaying on a laptop, where there is no real phone to probe. */
object Defaults {
    /** A typical mid-range phone main camera (about 26 mm equivalent). */
    val device = DeviceProfile(
        zoomMin = 0.6f,
        zoomMax = 10f,
        focalLengthMm = 5.6f,
        sensorWidthMm = 7.2f,
        analysisWidthPx = 640,
        evStepSize = 1f / 6f,
        evMin = -12,
        evMax = 12,
        modes = setOf(CaptureMode.AUTO, CaptureMode.NIGHT, CaptureMode.HDR, CaptureMode.BOKEH),
        supports60fps = true,
    )

    fun shotSpec(profile: Profile, keepClear: Map<String, NormRect> = emptyMap()) = ShotSpec(
        profile = profile,
        mustVisible = emptyList(),
        keepClear = keepClear,
        landscape = profile == Profile.DANCE || profile == Profile.TRAVEL,
    )
}
