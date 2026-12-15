package com.rehearsecam.director

import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.DeviceProfile
import com.rehearsecam.contracts.NormRect
import com.rehearsecam.contracts.SessionState
import kotlinx.serialization.json.*

/** Converts an untrusted director request into a camera command. Null means do not execute. */
object CameraTools {
    fun decode(
        name: String,
        args: JsonObject,
        state: SessionState,
        device: DeviceProfile,
        regions: Map<String, NormRect> = emptyMap(),
        supportsLowLightBoost: Boolean = false,
    ): CameraCommand? {
        when (state) {
            SessionState.PREFLIGHT, SessionState.SETUP, SessionState.REHEARSAL, SessionState.ARMED -> Unit
            else -> return null
        }
        return when (name) {
            "set_zoom" -> {
                val ratio = args.only("ratio")?.number() ?: return null
                if (device.zoomMin > device.zoomMax) return null
                CameraCommand.SetZoom(ratio.coerceIn(device.zoomMin, device.zoomMax))
            }
            "set_exposure_bias" -> {
                val value = args.only("steps") as? JsonPrimitive ?: return null
                if (value.isString || device.evMin > device.evMax) return null
                val steps = value.intOrNull ?: return null
                CameraCommand.SetExposureSteps(steps.coerceIn(device.evMin, device.evMax))
            }
            "set_mode" -> {
                val mode = args.only("mode")?.string() ?: return null
                device.modes.find { it.name.lowercase() == mode }?.let(CameraCommand::SetMode)
            }
            "low_light_boost" -> {
                val value = args.only("on") as? JsonPrimitive ?: return null
                if (!supportsLowLightBoost || value.isString) return null
                value.booleanOrNull?.let(CameraCommand::LowLightBoost)
            }
            "meter_on" -> {
                val region = args["region"]?.string() ?: return null
                val box = when (region) {
                    "box" -> {
                        if (args.keys != setOf("region", "box")) return null
                        val coords = args["box"] as? JsonArray ?: return null
                        if (coords.size != 4) return null
                        val (x0,y0,x1,y1) = coords.map { it.number() ?: return null }
                        NormRect(x0,y0,x1,y1)
                    }
                    "face", "hands", "object" -> {
                        if (args.size != 1) return null
                        regions[region] ?: return null
                    }
                    else -> return null
                }
                val clipped = NormRect(box.x0.coerceIn(0f,1f), box.y0.coerceIn(0f,1f),
                    box.x1.coerceIn(0f,1f), box.y1.coerceIn(0f,1f))
                if (clipped.x0 < clipped.x1 && clipped.y0 < clipped.y1) CameraCommand.MeterOn(clipped) else null
            }
            else -> null
        }
    }

    private fun JsonObject.only(key: String) = if (size == 1) get(key) else null
    private fun JsonElement.string() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonElement.number() = (this as? JsonPrimitive)?.takeUnless { it.isString }
        ?.floatOrNull?.takeIf { it.isFinite() }
}
