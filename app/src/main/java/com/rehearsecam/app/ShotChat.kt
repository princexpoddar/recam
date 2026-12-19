package com.rehearsecam.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.director.CapturePlanner
import com.rehearsecam.director.PlanQuestion
import com.rehearsecam.director.ShotPlanner

internal suspend fun editShot(input: String, session: SessionController, modelTurn: (suspend (String) -> String?)?) {
    val text = input.trim().take(512)
    if (text.isEmpty() || session.state !in setOf(SessionState.SETUP,SessionState.IDLE,SessionState.PREFLIGHT)) return
    val revision = session.revision
    val stage = session.state
    val original = session.spec
    val pending = session.questions
    val first = session.conversation.isEmpty()
    var result = CapturePlanner.plan(original, text, pending, firstTurn = first)
    if (modelTurn != null && pending.isEmpty() && result.shot == original &&
        result.questions == listOf(PlanQuestion.framing(original)) && result.note.isEmpty()) {
        val prompt = """Translate the latest camera request into a short English shot description. Current shot:
            ${ShotPlanner.describe(original)}. Recent edits: ${session.conversation.takeLast(2)}.
            Mention only requested visual changes. Supported choices include full body, waist up,
            face only, hands only, feet only, product, orientation, lock zoom and warm/cool/mono looks.
            If unclear reply UNKNOWN. User: $text""".trimIndent()
        modelTurn(prompt)?.take(512)?.let { reply ->
            val interpretation = ShotPlanner.parse(original,reply) ?: return@let
            val visual = interpretation.copy(shot = interpretation.shot.copy(medium = original.medium))
            result = CapturePlanner.plan(original, text, pending, visual, first)
        }
    }
    if (session.revision != revision || session.state != stage) return
    if (result.shot != original) session.changeSpec(result.shot)
    result.region?.let(session::askForRegion)
    session.planQuestions(result.questions)
    val question = result.questions.firstOrNull()?.prompt
    session.reply(text,listOfNotNull(result.note.takeIf { it.isNotBlank() },question ?: ShotPlanner.describe(session.spec)).joinToString(" "))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShotChat(session: SessionController, controls: CameraControls, submit: (String) -> Unit) {
    Disclosure("Plan my shot",session.plannerOpen,{ session.showPlanner(!session.plannerOpen) }) { PlanContent(session, controls, submit) }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.PlanContent(session: SessionController, controls: CameraControls, submit: (String) -> Unit) {
    run {
        val focus = LocalFocusManager.current
        var draft by remember { mutableStateOf("") }
        val question = session.questions.firstOrNull()
        val last = session.conversation.lastOrNull()
        fun send(answer: String) {
            focus.clearFocus()
            draft = ""
            submit(answer)
        }
        val confirmation = remember { BringIntoViewRequester() }
        LaunchedEffect(last, controls.planning) {
            if (last != null && !controls.planning) confirmation.bringIntoView()
        }
        if (controls.planning) {
            Text("Reading your request…", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        } else if (last != null) {
            Text("You asked: ${last.first}", style = MaterialTheme.typography.bodyMedium)
            Text("Current plan: ${ShotPlanner.describe(session.spec)}",
                Modifier.bringIntoViewRequester(confirmation).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium)
        }
        if (question != null) {
            val response = last?.second?.takeIf { it.endsWith(question.prompt) } ?: question.prompt
            Text(response,style = MaterialTheme.typography.titleMedium,color = Tokens.fg)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                question.choices.forEach { choice -> OutlineButton(choice,{ send(choice) },compact=true) }
                GhostButton("Skip",{ session.planQuestions(session.questions.drop(1)) })
            }
        } else {
            if (last != null && last.second != ShotPlanner.describe(session.spec)) Caption(last.second)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val shot = session.spec
                val timing = PlanQuestion.timing(shot)
                OutlineButton("Guide me",{ session.planQuestions(listOf(PlanQuestion.framing(shot)) + timing) }, compact=true)
                timing.forEach { q ->
                    val label = when (q) {
                        PlanQuestion.START -> "When to start"
                        PlanQuestion.STOP -> "When to stop"
                        else -> "When to shoot"
                    }
                    OutlineButton(label,{ session.planQuestions(listOf(q)) },compact=true)
                }
            }
        }
        OutlinedTextField(draft, { draft = it.take(512) }, Modifier.fillMaxWidth(),
            label = { Text(if (question == null) "What are you shooting?" else "Or answer in your own words") },
            placeholder = { Text(if (session.spec.isPhoto) "Three warm portraits after five seconds" else "Film my footwork for 30 seconds") },
            colors = fieldColors(), maxLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(if (controls.listening) "Finish speaking" else "Speak", { controls.dictate?.invoke() }, compact=true)
            OutlineButton("Apply", { send(draft) }, enabled = draft.isNotBlank() && !controls.planning, compact = true)
            if (session.canUndo) GhostButton("Undo",session::undoEdit)
            if (last != null) GhostButton("Reset",session::resetPlan)
        }
    }
}
