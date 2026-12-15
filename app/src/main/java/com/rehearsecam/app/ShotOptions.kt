package com.rehearsecam.app

import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.rehearsecam.contracts.Profile

@Composable
internal fun ShotOptions(session: SessionController) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) { Text("Shot options") }
    if (!expanded) return
    Choice("Review preset",session.spec.preset,listOf("dance_competition","sign_video","lesson","reel")) {
        session.changeSpec(session.spec.copy(preset=it))
    }
    if (session.profile in listOf(Profile.TRAVEL,Profile.PRODUCT)) {
        Choice("Pose",session.spec.style,listOf("front_relaxed","three_quarter","arms_up","hand_on_hip")) {
            session.changeSpec(session.spec.copy(style=it))
        }
    }
}

@Composable
private fun Choice(label: String, selected: String?, choices: List<String>, change: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }) { Text("$label · ${selected?.replace('_',' ') ?: "Default"}") }
        DropdownMenu(open,{ open = false }) {
            (listOf<String?>(null) + choices).forEach { choice ->
                DropdownMenuItem(text = { Text(choice?.replace('_',' ') ?: "Default") },
                    onClick = { change(choice); open = false })
            }
        }
    }
}
