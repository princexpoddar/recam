package com.rehearsecam.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

@Composable
internal fun ArchivePanel(storage: ArchiveQueue) {
    var expanded by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        val id = selected
        if (uri != null && id != null) storage.submit { export(id, uri) }
        selected = null
    }
    TextButton(onClick = { expanded = !expanded; if (expanded) storage.refresh() }) { Text("Saved sessions") }
    if (!expanded) return
    val list by storage.history.collectAsState()
    if (list.isEmpty()) Text("No saved sessions")
    list.forEach { row ->
        Text("${row.profile} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.createdAt))}")
        Row {
            TextButton(onClick = { selected = row.id; save.launch("RehearseCam-${row.id}.jsonl") }) { Text("Export JSONL") }
            TextButton(onClick = { storage.submit { delete(row.id) }; storage.refresh() }) { Text("Delete session") }
        }
    }
}
