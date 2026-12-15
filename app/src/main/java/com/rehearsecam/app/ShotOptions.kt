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
import com.rehearsecam.contracts.Profile

@Composable
internal fun ShotOptions(session: SessionController) {
    var expanded by remember { mutableStateOf(false) }
    Disclosure("Shot options", expanded, { expanded = !expanded }, icon = androidx.compose.material.icons.Icons.Outlined.Tune) {
        Choice("Review preset", session.spec.preset, listOf("dance_competition","sign_video","lesson","reel")) {
            session.changeSpec(session.spec.copy(preset = it))
        }
        if (session.profile in listOf(Profile.TRAVEL, Profile.PRODUCT)) {
            Choice("Pose", session.spec.style, listOf("front_relaxed","three_quarter","arms_up","hand_on_hip")) {
                session.changeSpec(session.spec.copy(style = it))
            }
        }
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
