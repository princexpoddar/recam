package com.rehearsecam.director

import com.rehearsecam.contracts.*
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class CameraToolsTest {
    private val device = DeviceProfile(.6f,3f,4f,6f,640,.5f,-2,2,setOf(CaptureMode.NONE,CaptureMode.HDR),false)

    private fun decode(name: String, args: String, state: SessionState = SessionState.SETUP,
        regions: Map<String,NormRect> = emptyMap(), boost: Boolean = false) =
        CameraTools.decode(name,ContractJson.json.parseToJsonElement(args).jsonObject,state,device,regions,boost)

    @Test fun clampsToLensAndExposureLimits() {
        assertEquals(CameraCommand.SetZoom(3f),decode("set_zoom","""{"ratio":20}"""))
        assertEquals(CameraCommand.SetExposureSteps(-2),decode("set_exposure_bias","""{"steps":-8}"""))
        assertEquals(CameraCommand.SetMode(CaptureMode.HDR),decode("set_mode","""{"mode":"hdr"}"""))
    }

    @Test fun rejectsInvalidInputsAndUnsupportedFeatures() {
        for (args in listOf("""{"ratio":"2"}""","""{"ratio":1e100}""","""{"ratio":2,"unknown":1}""","{}"))
            assertNull(decode("set_zoom",args))
        assertNull(decode("set_exposure_bias","""{"steps":1.5}"""))
        assertNull(decode("set_mode","""{"mode":"night"}"""))
        assertNull(decode("low_light_boost","""{"on":true}"""))
        assertNull(decode("low_light_boost","""{"on":"true"}""",boost=true))
        assertEquals(CameraCommand.LowLightBoost(true),decode("low_light_boost","""{"on":true}""",boost=true))
    }

    @Test fun respectsTakeAndReviewState() {
        for (state in listOf(SessionState.IDLE,SessionState.CAPTURE,SessionState.REVIEW))
            assertNull(decode("set_zoom","""{"ratio":1.5}""",state))
    }

    @Test fun resolvesLiveRegionsAndRejectsEmptyBoxes() {
        val face = NormRect(.2f,.2f,.8f,.8f)
        assertEquals(CameraCommand.MeterOn(face),decode("meter_on","""{"region":"face"}""",regions=mapOf("face" to face)))
        assertNull(decode("meter_on","""{"region":"hands"}"""))
        assertNull(decode("meter_on","""{"region":"box","box":[2,0,3,1]}"""))
        assertEquals(CameraCommand.MeterOn(NormRect(0f,0f,1f,1f)),
            decode("meter_on","""{"region":"box","box":[-1,0,2,1]}"""))
    }
}
