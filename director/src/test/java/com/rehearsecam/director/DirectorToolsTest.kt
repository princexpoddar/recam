package com.rehearsecam.director

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class DirectorToolsTest {
    private val spec = ShotSpec(Profile.DANCE,emptyList(),emptyMap(),true)
    private val request = """[{"name":"set_profile","args":{"name":"travel"}},
        {"name":"set_shot_spec","args":{"orientation":"portrait","must_visible":["full_body"],"keep_clear":["waterfall"],"style":"cinematic"}},
        {"name":"mark_keep_clear","args":{"label":"waterfall","box":[0.55,0.05,0.95,0.7]}},
        {"name":"say","args":{"text":"Keep the waterfall in view.","priority":"guidance"}}]"""
    private fun decode(text: String,image: Boolean=true,state: SessionState=SessionState.SETUP) =
        DirectorTools.decode(text,state,spec,null,emptyMap(),false,image)
    @Test fun waterfallUsesOnlyImageGroundedRegions() {
        val actions=decode(request)
        val shot=(actions[2] as Action.Spec).value
        assertEquals(Profile.TRAVEL,shot.profile)
        assertEquals("cinematic",shot.style)
        assertFalse(shot.landscape)
        assertEquals(NormRect(.55f,.05f,.95f,.7f),shot.keepClear["waterfall"])
        assertThrows(IllegalArgumentException::class.java) { decode(request,false) }
    }
    @Test fun rejectStaleAndOverlongTurns() {
        assertThrows(IllegalArgumentException::class.java) { decode(request,state=SessionState.CAPTURE) }
        val five = "[" + List(5) { """{"name":"capture_burst","args":{"n":1}}""" }.joinToString(",") + "]"
        assertThrows(IllegalArgumentException::class.java) { decode(five) }
        assertThrows(IllegalArgumentException::class.java) { decode("""[{"name":"start_recording","args":{}}]""") }
        assertEquals(Action.Run(Command.Photos(8)),decode("""[{"name":"capture_burst","args":{"n":900}}]""").single())
    }
}
