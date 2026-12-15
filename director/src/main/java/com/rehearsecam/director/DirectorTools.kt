package com.rehearsecam.director

import com.rehearsecam.contracts.*
import kotlinx.serialization.json.*

sealed interface Action {
    data class Spec(val value: ShotSpec, val requestedRegions: List<String> = emptyList()): Action
    data class Camera(val command: CameraCommand): Action
    data class Speak(val words: Utterance): Action
    data class Rehearse(val seconds: Int): Action
    data class Run(val command: Command): Action
    data class Export(val aspect: Aspect): Action
}

/** Validate the whole response before any side effects. Validate each request against the live state. */
object DirectorTools {
    const val schema = """Return only a JSON array of up to four objects {"name":"tool","args":{}}.
Every item has exactly two keys, "name" and "args". Example for a talking-head portrait:
[{"name":"set_profile","args":{"name":"talk"}},{"name":"set_shot_spec","args":{"orientation":"portrait","must_visible":["face"]}}]
Use only requested options. Portrait means orientation="portrait". Use full_body for a whole person. Put background objects in keep_clear.
Tools: set_profile(name=dance|sign|talk|travel|cooking|product), set_shot_spec(must_visible=[strings],keep_clear=[labels],orientation=portrait|landscape,style=string,duration_s=integer,preset=string,alert_policy=silent|normal), mark_keep_clear(label,box_2d=[y_min,x_min,y_max,x_max]), choose_pose_template(id=three_quarter|front_relaxed|arms_up|hand_on_hip), set_zoom(ratio), set_exposure_bias(steps), set_mode(mode), meter_on(region=face|hands|object|box,box optional), low_light_boost(on), say(text,priority=info|guidance), request_rehearsal(duration_s), capture_burst(n), start_recording(), stop_recording(), export_reframe(aspect=16:9|9:16).
Only mark objects visible in the supplied image. Use integer box_2d coordinates from 0 to 1000 with top-left origin. Use at most 18 words for say."""
    fun decode(raw: String, state: SessionState, original: ShotSpec, device: DeviceProfile?,
        regions: Map<String,NormRect>, boost: Boolean, hasImage: Boolean): List<Action> {
        require(raw.length <= 16000)
        val calls = Json.parseToJsonElement(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()).jsonArray
        require(calls.size in 1..4)
        var spec = original
        val setup = state in setOf(SessionState.SETUP,SessionState.PREFLIGHT)
        return calls.map { item ->
            val call = item.jsonObject
            require(call.keys == setOf("name","args"))
            val a = call.getValue("args").jsonObject
            fun str(key: String): String = a.getValue(key).jsonPrimitive.let {
                require(it.isString && it.content.isNotBlank() && it.content.length <= 240); it.content
            }
            fun number(key: String) = a.getValue(key).jsonPrimitive.let { require(!it.isString); it.int }
            fun fields(vararg keys: String) = require(a.keys == keys.toSet())
            fun strings(key: String) = a.getValue(key).jsonArray.also { require(it.size <= 16) }.map {
                val v = it.jsonPrimitive
                require(v.isString && v.content.length in 1..64); v.content
            }
            fun changed(value: ShotSpec, regions: List<String> = emptyList()): Action { require(setup); spec = value; return Action.Spec(value,regions) }
            when (val name = call.getValue("name").jsonPrimitive.content) {
                "set_profile" -> { fields("name"); val p = Profile.valueOf(str("name").uppercase())
                    changed(spec.copy(profile=p,silentDuringTake=p==Profile.DANCE,landscape=p==Profile.DANCE)) }
                "set_shot_spec" -> {
                    require(a.isNotEmpty() && a.keys.all { it in setOf("must_visible","keep_clear","orientation","style","duration_s","preset","alert_policy") })
                    val orientation = a["orientation"]?.let { str("orientation").also { s -> require(s in setOf("portrait","landscape")) } }
                    val alerts = a["alert_policy"]?.let { str("alert_policy").also { s -> require(s in setOf("silent","normal")) } }
                    val keep = a["keep_clear"]?.let { strings("keep_clear") }
                    changed(spec.copy(mustVisible=a["must_visible"]?.let { strings("must_visible") } ?: spec.mustVisible,
                        keepClear=keep?.let { labels -> spec.keepClear.filterKeys { it in labels } } ?: spec.keepClear,
                        landscape=orientation?.let { it=="landscape" } ?: spec.landscape,
                        style=a["style"]?.let { str("style") } ?: spec.style, preset=a["preset"]?.let { str("preset") } ?: spec.preset,
                        durationS=a["duration_s"]?.let { number("duration_s").coerceIn(1,3600) } ?: spec.durationS,
                        silentDuringTake=alerts?.let { it=="silent" } ?: spec.silentDuringTake),keep.orEmpty())
                }
                "mark_keep_clear" -> {
                    require(hasImage)
                    val key = if ("box_2d" in a) "box_2d" else "box"
                    fields("label",key)
                    val values = a.getValue(key).jsonArray.also { require(it.size == 4) }.map {
                        val v = it.jsonPrimitive
                        require(!v.isString && v.float.isFinite())
                        v
                    }
                    // Gemma may use its native thousandths even when it names the argument "box".
                    val native = key == "box_2d" || values.any { it.float > 1 } && values.all { it.intOrNull != null }
                    val region = if (native) {
                        val (top,left,bottom,right) = values.map { v -> v.int.also { require(it in 0..1000) } / 1000f }
                        NormRect(left,top,right,bottom)
                    } else {
                        val (left,top,right,bottom) = values.map { it.float.coerceIn(0f,1f) }
                        NormRect(left,top,right,bottom)
                    }
                    require(region.x1 > region.x0 && region.y1 > region.y0)
                    changed(spec.copy(keepClear=spec.keepClear + (str("label") to region)))
                }
                "choose_pose_template" -> { fields("id"); val id=str("id")
                    require(id in setOf("front_relaxed","arms_up","three_quarter","hand_on_hip")); changed(spec.copy(style=id)) }
                "say" -> { fields("text","priority"); require(state != SessionState.CAPTURE)
                    val words=str("text"); require(words.split(Regex("\\s+")).size<=18)
                    val priority=Priority.valueOf(str("priority").uppercase()); require(priority != Priority.CRITICAL)
                    Action.Speak(Utterance(words,priority,"DIRECTOR")) }
                "request_rehearsal" -> { fields("duration_s"); require(state==SessionState.SETUP)
                    Action.Rehearse(number("duration_s").coerceIn(1,60)) }
                "capture_burst" -> { fields("n"); require(state in setOf(SessionState.SETUP,SessionState.REHEARSAL,SessionState.ARMED))
                    Action.Run(Command.Photos(number("n").coerceIn(1,8))) }
                "start_recording" -> { fields(); require(state==SessionState.ARMED); Action.Run(Command.Start) }
                "stop_recording" -> { fields(); require(state==SessionState.CAPTURE); Action.Run(Command.Stop) }
                "export_reframe" -> { fields("aspect"); require(state==SessionState.REVIEW)
                    Action.Export(when(str("aspect")) { "16:9" -> Aspect.LANDSCAPE_16_9; "9:16" -> Aspect.VERTICAL_9_16; else -> error("Invalid aspect") }) }
                else -> Action.Camera(requireNotNull(CameraTools.decode(name,a,state,requireNotNull(device),regions,boost)))
            }
        }.also { actions ->
            // A transition or capture must be last. Later actions would have a stale state.
            require(actions.dropLast(1).none { it is Action.Run || it is Action.Rehearse || it is Action.Export })
        }
    }
}
