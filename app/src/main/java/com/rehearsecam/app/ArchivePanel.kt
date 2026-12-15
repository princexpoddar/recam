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
    Disclosure("Saved sessions", expanded, { expanded = !expanded; if (expanded) storage.refresh(rank) }) {
        if (list.isEmpty()) Caption("Sessions you record appear here.")
        list.forEach { row ->
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(humanize(row.profile), style = MaterialTheme.typography.titleSmall, color = Tokens.ink)
                    Caption(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(java.util.Date(row.createdAt)))
                }
                val saved = takes[row.id].orEmpty()
                saved.forEachIndexed { i, take ->
                    Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Take ${i + 1}", style = MaterialTheme.typography.bodyMedium, color = Tokens.ink)
                            Caption(if (saved.size > 1 && take.id in bestIds) "Best take, score ${(take.takeScore * 100).toInt()}%"
                                else "Score ${(take.takeScore * 100).toInt()}%",
                                color = if (saved.size > 1 && take.id in bestIds) Tokens.good else Tokens.ink3)
                        }
                        QuietButton("Play take", {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                .setDataAndType(android.net.Uri.parse(take.mediaUri), "video/mp4")
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try { context.startActivity(intent) }
                            catch (_: android.content.ActivityNotFoundException) { storage.error.value = "Install a video player to open this take." }
                        }, color = Tokens.ink)
                        if (take.id in logs) QuietButton("Export take log", {
                            selected = take.id
                            save.launch("take-${take.id}.jsonl")
                        })
                    }
                }
                val stills = photos[row.id].orEmpty()
                if (stills.isNotEmpty()) {
                    var showPhotos by remember(row.id) { mutableStateOf(false) }
                    Divider()
                    Disclosure("Selected photos", showPhotos, { showPhotos = !showPhotos }) {
                        stills.forEach { photo ->
                            val reasons = photo.reasonsJson?.let {
                                com.rehearsecam.contracts.ContractJson.json.decodeFromString<List<String>>(it)
                            }.orEmpty()
                            PhotoPreview(android.net.Uri.parse(photo.uri), reasons.joinToString(", "))
                        }
                    }
                }
                Row {
                    QuietButton("Export JSONL", { selected = row.id; save.launch("RehearseCam-${row.id}.jsonl") })
                    Spacer(Modifier.weight(1f))
                    QuietButton("Delete session", { storage.submit { delete(row.id) }; storage.refresh(rank) }, color = Tokens.record)
                }
            }
        }
    }
}
