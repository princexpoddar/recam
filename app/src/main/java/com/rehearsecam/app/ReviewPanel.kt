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
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rehearsecam.app.ui.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.rehearsecam.contracts.TakeReport

@Composable
internal fun ReviewPanel(session: SessionController, report: TakeReport, summarize: (suspend (String) -> String?)?) {
    val uri = session.media
    val context = LocalContext.current
    val player = remember(uri) {
        uri?.let { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(it)); prepare() } }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    if (player != null) AndroidView(factory = { PlayerView(it) }, update = { it.player = player },
        modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(Tokens.radiusPreview)).background(Tokens.well))
    var status by remember(uri) { mutableStateOf("") }
    var exporting by remember(uri) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Panel {
        report.presetPassed?.let {
            Text(if (it) "Passes the preset checks" else "Some preset checks need another look",
                style = MaterialTheme.typography.labelMedium, color = if (it) Tokens.good else Tokens.accent)
        }
        Text(report.recommendation, style = MaterialTheme.typography.titleMedium, color = Tokens.ink)
        if (session.audioSummary.isNotEmpty()) Caption(session.audioSummary, color = Tokens.ink2)
        var summary by remember(uri) { mutableStateOf("") }
        if (summary.isNotBlank()) Lede(summary)
        if (summarize != null && summary.isBlank()) QuietButton("Summarize take", {
            scope.launch {
                val facts = listOf(report.recommendation) + report.issues.map { "${it.code} at ${it.startMs} ms." }
                val order = summarize("Select up to three distinct fact indices for a take summary. Reply with comma-separated integers only. " +
                    facts.mapIndexed { i,f -> "$i $f" }.joinToString(" ").take(4000))
                summary = order?.split(",")?.mapNotNull { it.trim().toIntOrNull()?.let(facts::getOrNull) }
                    ?.distinct()?.take(3)?.joinToString(" ").orEmpty().ifBlank { report.recommendation }
            }
        }, color = Tokens.ink, inline = true)
    }

    if (report.scores.isNotEmpty()) Section("Scores") {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            report.scores.forEach { (key,value) -> ScoreRow(humanize(key), value) }
        }
    }

    if (report.issues.isNotEmpty()) Section("Moments to check") {
        Column {
            report.issues.forEachIndexed { i, issue ->
                if (i > 0) Divider()
                Row(Modifier.fillMaxWidth().clickable(enabled = player != null) { player?.seekTo(issue.startMs); player?.pause() }
                    .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(clock(issue.startMs), Modifier.width(44.dp), style = MaterialTheme.typography.labelMedium, color = Tokens.accent)
                    Text(humanize(issue.code) + (issue.part?.let { ", ${it.replace('_',' ')}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = Tokens.ink)
                }
            }
        }
    }

    if (uri != null) Section("Export") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Aspect.entries.forEach { aspect ->
                SecondaryButton(if (aspect == Aspect.LANDSCAPE_16_9) "Export 16:9" else "Export 9:16", {
                    exporting = true
                    status = "Exporting"
                    scope.launch {
                        try {
                            exportTake(context,uri,report,aspect,session::crops)
                            status = "Saved to Movies/RehearseCam/Exports"
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = e.message ?: "Export failed" }
                        finally { exporting = false }
                    }
                }, Modifier.weight(1f), enabled = !exporting)
            }
        }
        if (status.isNotEmpty()) Caption(status, color = Tokens.ink2)
    }
}
