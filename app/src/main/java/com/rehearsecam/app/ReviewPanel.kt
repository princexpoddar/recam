package com.rehearsecam.app

import com.rehearsecam.export.exportTake

import kotlinx.coroutines.launch
import com.rehearsecam.contracts.Aspect
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.rehearsecam.contracts.TakeReport

@Composable
internal fun ReviewPanel(session: SessionController, report: TakeReport, director: com.rehearsecam.director.LocalDirector) {
    val uri = session.media
    val context = LocalContext.current
    val player = remember(uri) {
        uri?.let { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(it)); prepare() } }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    if (player != null) AndroidView(factory = { PlayerView(it) }, update = { it.player = player },
        modifier = Modifier.fillMaxWidth().height(210.dp))
    var status by remember(uri) { mutableStateOf("") }
    var exporting by remember(uri) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (uri != null) Row {
        Aspect.entries.forEach { aspect ->
            TextButton(enabled = !exporting, onClick = {
                exporting = true
                status = "Exporting…"
                scope.launch {
                    try {
                        exportTake(context,uri,report,aspect,session::crops)
                        status = "Saved to Movies/RehearseCam/Exports"
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { status = e.message ?: "Export failed" }
                    finally { exporting = false }
                }
            }) { Text(if (aspect == Aspect.LANDSCAPE_16_9) "Export 16:9" else "Export 9:16") }
        }
    }
    if (status.isNotEmpty()) Text(status)
    Text(report.recommendation)
    report.presetPassed?.let { Text(if (it) "Preset checks passed" else "Preset checks need review") }
    if (session.audioSummary.isNotEmpty()) Text(session.audioSummary)
    var summary by remember(uri) { mutableStateOf("") }
    if (director.available) TextButton(onClick = {
        scope.launch {
            val facts = listOf(report.recommendation) + report.issues.map { "${it.code} at ${it.startMs} ms." }
            val order = director.turn("Select up to three distinct fact indices for a take summary. Reply with comma-separated integers only. " +
                facts.mapIndexed { i,f -> "$i $f" }.joinToString(" ").take(4000))
            summary = order?.split(",")?.mapNotNull { it.trim().toIntOrNull()?.let(facts::getOrNull) }
                ?.distinct()?.take(3)?.joinToString(" ").orEmpty().ifBlank { report.recommendation }
        }
    }) { Text("Summarize take") }
    if (summary.isNotBlank()) Text(summary)
    report.scores.forEach { (key,value) -> Text("${key.replace('_',' ')} · ${(100*value).toInt()}%") }
    report.issues.forEach { issue ->
        TextButton(onClick = { player?.seekTo(issue.startMs); player?.pause() }, enabled = player != null) {
            Text("${issue.startMs/1000f} s · ${issue.code.replace('_',' ')} ${issue.part.orEmpty()}")
        }
    }
}
