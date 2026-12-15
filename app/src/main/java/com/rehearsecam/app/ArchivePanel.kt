package com.rehearsecam.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.*
import com.rehearsecam.app.ui.*

@Composable
internal fun ArchivePanel(storage: ArchiveQueue, rank: (List<com.rehearsecam.contracts.TakeReport>) -> List<Int>) {
    var expanded by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        val id = selected
        if (uri != null && id != null) storage.submit { export(id, uri) }
        selected = null
    }
    val list by storage.history.collectAsState()
    val takes by storage.takesBySession.collectAsState()
    val logs by storage.availableLogs.collectAsState()
    val photos by storage.photosBySession.collectAsState()
    val bestIds by storage.bestTakeIds.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    Disclosure("Saved sessions", expanded, { expanded = !expanded; if (expanded) storage.refresh(rank) },
        icon = androidx.compose.material.icons.Icons.Outlined.History) {
        if (list.isEmpty()) Caption("Sessions you record appear here.")
        list.forEachIndexed { index, row ->
            if (index > 0) Divider()
            val saved = takes[row.id].orEmpty()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(com.rehearsecam.contracts.Profile.entries.firstOrNull { it.name == row.profile }?.let(::profileIcon)
                    ?: androidx.compose.material.icons.Icons.Outlined.Videocam)
                Column(Modifier.weight(1f)) {
                    Text(humanize(row.profile), style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
                    Caption(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(java.util.Date(row.createdAt)))
                }
                Badge(if (saved.size == 1) "1 take" else "${saved.size} takes", Tone.NEUTRAL)
            }
            saved.forEachIndexed { i, take ->
                val best = saved.size > 1 && take.id in bestIds
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Take ${i + 1}", style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
                            if (best) Badge("Best", Tone.SUCCESS)
                        }
                        Caption("Score ${(take.takeScore * 100).toInt()}%")
                    }
                    if (take.id in logs) GhostButton("Export take log", {
                        selected = take.id
                        save.launch("take-${take.id}.jsonl")
                    })
                    OutlineButton("Play take", {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(android.net.Uri.parse(take.mediaUri), "video/mp4")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try { context.startActivity(intent) }
                        catch (_: android.content.ActivityNotFoundException) { storage.error.value = "Install a video player to open this take." }
                    }, compact = true, icon = androidx.compose.material.icons.Icons.Outlined.PlayArrow)
                }
            }
            val stills = photos[row.id].orEmpty()
            if (stills.isNotEmpty()) {
                var showPhotos by remember(row.id) { mutableStateOf(false) }
                GhostButton(if (showPhotos) "Hide selected photos" else "Selected photos (${stills.size})", { showPhotos = !showPhotos },
                    color = Tokens.brand, inline = true)
                if (showPhotos) stills.forEach { photo ->
                    val reasons = photo.reasonsJson?.let {
                        com.rehearsecam.contracts.ContractJson.json.decodeFromString<List<String>>(it)
                    }.orEmpty()
                    PhotoPreview(android.net.Uri.parse(photo.uri), reasons.joinToString(", "))
                }
            }
            Row {
                GhostButton("Export JSONL", { selected = row.id; save.launch("RehearseCam-${row.id}.jsonl") },
                    icon = androidx.compose.material.icons.Icons.Outlined.FileDownload, inline = true)
                Spacer(Modifier.weight(1f))
                GhostButton("Delete session", { storage.submit { delete(row.id) }; storage.refresh(rank) },
                    color = Tokens.destructive, icon = androidx.compose.material.icons.Icons.Outlined.DeleteOutline, inline = true)
            }
        }
    }
}
