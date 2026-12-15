package com.rehearsecam.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

@Composable
internal fun ArchivePanel(storage: ArchiveQueue, rank: (List<com.rehearsecam.contracts.TakeReport>) -> List<Int>) {
    var expanded by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        val id = selected
        if (uri != null && id != null) storage.submit { export(id, uri) }
        selected = null
    }
    TextButton(onClick = { expanded = !expanded; if (expanded) storage.refresh(rank) }) { Text("Saved sessions") }
    if (!expanded) return
    val list by storage.history.collectAsState()
    val takes by storage.takesBySession.collectAsState()
    val logs by storage.availableLogs.collectAsState()
    val photos by storage.photosBySession.collectAsState()
    val bestIds by storage.bestTakeIds.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    if (list.isEmpty()) Text("No saved sessions")
    list.forEach { row ->
        Text("${row.profile} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.createdAt))}")
        val saved = takes[row.id].orEmpty()
        var showPhotos by remember(row.id) { mutableStateOf(false) }
        if (!photos[row.id].isNullOrEmpty()) {
            TextButton(onClick = { showPhotos = !showPhotos }) { Text("Selected photos") }
            if (showPhotos) photos[row.id].orEmpty().forEach { photo ->
                val reasons = photo.reasonsJson?.let { com.rehearsecam.contracts.ContractJson.json.decodeFromString<List<String>>(it) }.orEmpty()
                PhotoPreview(android.net.Uri.parse(photo.uri),reasons.joinToString())
            }
        }
        saved.forEachIndexed { i, take ->
            val label = "Take ${i+1}" + if (saved.size > 1 && take.id in bestIds) " · Best score" else ""
            Text("$label · ${(take.takeScore*100).toInt()}%")
            Row {
                TextButton(onClick = {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                        .setDataAndType(android.net.Uri.parse(take.mediaUri),"video/mp4")
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try { context.startActivity(intent) }
                    catch (_: android.content.ActivityNotFoundException) { storage.error.value = "Install a video player to open this take." }
                }) { Text("Play take") }
                if (take.id in logs) TextButton(onClick = {
                    selected = take.id
                    save.launch("take-${take.id}.jsonl")
                }) { Text("Export take log") }
            }
        }
        Row {
            TextButton(onClick = { selected = row.id; save.launch("RehearseCam-${row.id}.jsonl") }) { Text("Export JSONL") }
            TextButton(onClick = { storage.submit { delete(row.id) }; storage.refresh(rank) }) { Text("Delete session") }
        }
    }
}
