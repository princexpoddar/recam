package com.rehearsecam.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.director.ShotPlanner

internal suspend fun editShot(input: String, session: SessionController, modelTurn: (suspend (String) -> String?)?) {
    val text = input.trim().take(512)
    if (text.isEmpty() || session.state !in setOf(SessionState.SETUP,SessionState.IDLE,SessionState.PREFLIGHT)) return
    val revision = session.revision
    val stage = session.state
    val original = session.spec
    var edit = ShotPlanner.parse(original,text)
    if (modelTurn != null) {
        val prompt = """Translate the latest camera request into a short English shot description. Current shot:
            ${ShotPlanner.describe(original)}. Recent edits: ${session.conversation.takeLast(2)}.
            Mention only requested changes. Supported choices include photo/video, full body, waist up,
            face only, hands only, feet only, product, orientation, lock zoom, timer and warm/cool/mono looks.
            If unclear reply UNKNOWN. User: $text""".trimIndent()
        modelTurn(prompt)?.take(512)?.let { reply ->
            val interpretation = ShotPlanner.parse(original,reply) ?: return@let
            val explicit = ShotPlanner.parse(interpretation.shot,text)
            edit = ShotPlanner.Edit(explicit?.shot ?: interpretation.shot, explicit?.region ?: interpretation.region)
        }
    }
    if (session.revision != revision || session.state != stage) return
    val result = edit
    if (result == null) {
        session.reply(text,"What should stay in frame? Try “waist up”, “full body” or “product photo”.")
    } else {
        session.changeSpec(result.shot)
        result.region?.let(session::askForRegion)
        session.reply(text, ShotPlanner.describe(session.spec))
    }
}

@Composable
internal fun ShotChat(session: SessionController, controls: CameraControls, submit: (String) -> Unit) {
    Disclosure("Plan my shot",session.plannerOpen,{ session.plannerOpen = !session.plannerOpen }) {
        var draft by remember { mutableStateOf("") }
        session.conversation.takeLast(2).forEach { (request,reply) -> Caption(request); Text(reply) }
        OutlinedTextField(draft, { draft = it.take(512) }, Modifier.fillMaxWidth(),
            label = { Text("What are you shooting?") }, placeholder = { Text("A warm, waist-up portrait. My hands can leave the frame.") })
        if (session.conversation.isEmpty()) {
            val examples = if (session.spec.isPhoto) listOf("Warm travel portrait","Product photo") else listOf("Waist-up reel","Full body dance video")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                examples.forEach { example -> OutlineButton(example,{ submit(example) }, compact=true) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(if (controls.listening) "Finish speaking" else "Speak", { controls.dictate?.invoke() }, compact=true)
            OutlineButton("Apply", { submit(draft); draft = "" }, enabled = draft.isNotBlank(), compact = true)
        }
        if (session.conversation.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (session.canUndo) GhostButton("Undo",session::undoEdit)
            if (session.conversation.isNotEmpty()) GhostButton("Reset",session::resetPlan)
        }
    }
}
