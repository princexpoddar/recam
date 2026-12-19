package com.rehearsecam.app

import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.director.ShotPlanner

@Composable
internal fun ShotOptions(session: SessionController) {
    var expanded by remember { mutableStateOf(false) }
    Disclosure("Shot options", expanded, { expanded = !expanded }, icon = androidx.compose.material.icons.Icons.Outlined.Tune) { ShotOptionsContent(session) }
}

@Composable
internal fun ColumnScope.ShotOptionsContent(session: SessionController) {
    run {
        val s = session.spec
        Choice("Mode", ShotMode.of(s, session.sceneMode).label, ShotMode.entries.map { it.label }) { label ->
            ShotMode.entries.firstOrNull { it.label == label }?.let { mode ->
                session.sceneMode = mode == ShotMode.SCENE
                session.changeSpec(s.inMode(mode, photo = mode.startsAsPhoto(s.isPhoto)))
            }
        }
        if (s.profile == Profile.PRODUCT) {
            Choice("Product framing", s.productView, listOf("whole item","detail","flat lay")) { session.changeSpec(s.copy(productView=it ?: "whole item")) }
            Choice("Subject", s.subject.name.lowercase(), listOf("object","held_object")) { name ->
                session.changeSpec(s.copy(subject=if (name == "held_object") Subject.HELD_OBJECT else Subject.OBJECT))
            }
        } else {
            Choice("Framing", ShotPlanner.crops.entries.firstOrNull { it.value == s.mustVisible.singleOrNull() }?.key, ShotPlanner.crops.keys.toList()) {
                session.changeSpec(s.copy(mustVisible=listOfNotNull(ShotPlanner.crops[it]), customReview=true))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hands may leave frame", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
                BrandSwitch("hands" in s.allowedCrop) { allow ->
                    session.changeSpec(s.copy(allowedCrop=if (allow) listOf("hands") else emptyList(), customReview=true))
                }
            }
        }
        Choice("Orientation", (if (s.landscape) "landscape" else "portrait").takeIf { s.fixedOrientation }, listOf("portrait","landscape")) {
            session.changeSpec(s.copy(landscape=if (it==null) s.landscape else it=="landscape",fixedOrientation=it!=null))
        }
        Choice("Guidance", s.guidance.name.lowercase(), Guidance.entries.map { it.name.lowercase() }) {
            session.changeSpec(s.copy(guidance=if (it == null) Guidance.SPOKEN else Guidance.valueOf(it.uppercase())))
        }
        if (!s.isPhoto) Caption("Spoken directions pause while filming. Voice commands still work.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lock zoom", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            BrandSwitch(s.lockZoom) { session.changeSpec(s.copy(lockZoom=it)) }
        }
        if (s.isPhoto) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vertical and horizontal", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            BrandSwitch(s.bothOrientations) { session.changeSpec(s.copy(bothOrientations = it)) }
        }
        if (s.lockExposure) OutlineButton("Resume auto exposure", {session.changeSpec(s.copy(lockExposure=false))},compact=true)
        if (s.isPhoto) {
            Choice("Shutter", s.trigger.name.lowercase(), Trigger.entries.map { it.name.lowercase() }) {
                session.changeSpec(s.copy(trigger=if (it == null) Trigger.MANUAL else Trigger.valueOf(it.uppercase())))
            }
            Choice("Photos per shot", s.count.toString(), (1..8).map(Int::toString)) {
                session.changeSpec(s.copy(count=it?.toIntOrNull() ?: 1))
            }
            val suggested = when {
                s.tracksObject -> "Original"
                (session.latest?.luma?.global ?: .5f) < .32f -> "Bright"
                s.profile == Profile.TRAVEL -> "Warm"
                else -> "Original"
            }
            Choice("Look · try $suggested", s.look, ShotPlanner.looks) { session.changeSpec(s.copy(look=it)) }
        }
        if (!s.isPhoto) Choice("Review preset", session.spec.preset, listOf("dance_competition","sign_video","lesson","reel")) {
            session.changeSpec(session.spec.copy(preset = it))
        }
        if (s.isPhoto && !s.tracksObject) {
            Choice("Pose · try ${if (s.profile==Profile.TRAVEL) "Three-quarter" else "Front relaxed"}", session.spec.style, listOf("front_relaxed","three_quarter","arms_up","hand_on_hip")) {
                session.changeSpec(session.spec.copy(style = it))
            }
        }
        OutlineButton("Camera checks",session::checks,compact=true)
    }
}

@Composable
private fun Choice(label: String, selected: String?, choices: List<String>, change: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            Badge(selected?.let(::humanize) ?: "Default", if (selected == null) Tone.NEUTRAL else Tone.BRAND)
            Icon(androidx.compose.material.icons.Icons.Outlined.UnfoldMore, null, Modifier.size(18.dp), tint = Tokens.mutedFg)
        }
        DropdownMenu(open, { open = false }, containerColor = Tokens.card) {
            (listOf<String?>(null) + choices).forEach { choice ->
                DropdownMenuItem(text = { Text(choice?.let(::humanize) ?: "Default") },
                    onClick = { change(choice); open = false })
            }
        }
    }
}
