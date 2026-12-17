package com.rehearsecam.app

import com.rehearsecam.export.exportTake

import android.content.Context
import com.rehearsecam.contracts.*
import com.rehearsecam.director.*
import kotlinx.coroutines.*

internal suspend fun runDirector(context: Context, text: String, director: LocalDirector, session: SessionController,
    controls: CameraControls, scope: CoroutineScope) {
    val stage = session.state
    val source = session.media
    val device = controls.camera
    val original = session.spec
    val request = SetupRequest.parse(text)
    fun respectRequest(spec: ShotSpec) = spec.copy(
        landscape=request.landscape ?: spec.landscape,
        fixedOrientation=request.landscape != null || spec.fixedOrientation,
        mustVisible=if (request.fullBody) (spec.mustVisible + "full_body").distinct() else spec.mustVisible,
        style=if (request.cinematic) "cinematic" else spec.style)
    fun fallback() {
        val command = session.parse(text)
        if (command != null) dispatch(command,session,controls,scope)
        else if (stage == SessionState.SETUP && request.label != null) {
            session.changeSpec(respectRequest(original.copy(profile=Profile.TRAVEL,silentDuringTake=false)))
            session.askForRegion(requireNotNull(request.label))
        } else controls.message = "Try “rehearse”, “wider”, “start”, “stop”, or “six photos”."
    }
    if (!director.available) { fallback(); return }
    val jpeg = if (stage == SessionState.SETUP) controls.keyframe?.invoke() else null
    val reply = director.turn("${DirectorTools.schema}\nCurrent state: $stage. Shot: $original. Supported modes: ${device?.profile?.modes}. User: ${text.take(512)}",jpeg)
    if (session.state != stage || session.media != source || controls.camera !== device || controls.busy) return
    if (reply == null) { fallback(); return }
    val frame = session.latest
    val regions = buildMap {
        frame?.face?.box?.let { put("face",it) }
        val hands = frame?.hands.orEmpty().flatMap { it.landmarks }
        if (hands.isNotEmpty()) put("hands",NormRect(hands.minOf { it.x }, hands.minOf { it.y }, hands.maxOf { it.x }, hands.maxOf { it.y }))
        frame?.subjectMask?.let { put("object",it) }
    }
    val actions = try { DirectorTools.decode(reply,stage,original,device?.profile,regions,device?.supportsBoost==true,jpeg!=null) }
        catch (e: RuntimeException) { fallback(); return }
    val requestedRegions = linkedSetOf<String>()
    request.label?.let(requestedRegions::add)
    for (action in actions) {
        if (session.state != stage || controls.camera !== device) return
        android.util.Log.i("SolakeMetrics","director_action=${action.javaClass.simpleName}")
        when (action) {
            is Action.Spec -> {
                session.changeSpec(respectRequest(action.value))
                requestedRegions.addAll(action.requestedRegions)
            }
            is Action.Camera -> device?.execute(action.command)
            is Action.Speak -> { controls.message=action.words.text; controls.say?.invoke(action.words) }
            is Action.Run -> dispatch(action.command,session,controls,scope)
            is Action.Export -> if (source != null) session.report?.let {
                exportTake(context,source,it,action.aspect,session::crops)
                controls.message="Saved to Movies/Solake/Exports"
            }
            is Action.Rehearse -> {
                session.advance()
                controls.message="Rehearse for ${action.seconds} seconds."
                delay(action.seconds*1000L)
                if (session.state == SessionState.REHEARSAL && session.plan == null) session.advance()
            }
        }
    }
    requestedRegions.firstOrNull { it !in session.spec.keepClear }?.let(session::askForRegion)
}
