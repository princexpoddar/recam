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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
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
    if (player != null) GlassCard(padding = 8.dp) {
        AndroidView(factory = { PlayerView(it) }, update = { it.player = player },
            modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(Tokens.radiusXl)).background(Tokens.well))
    }
    var status by remember(uri) { mutableStateOf("") }
    var exporting by remember(uri) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Take verdict", Modifier.weight(1f))
            report.presetPassed?.let { Badge(if (it) "Preset passed" else "Preset needs review", if (it) Tone.SUCCESS else Tone.WARNING) }
        }
        Text(report.recommendation, style = MaterialTheme.typography.titleLarge, color = Tokens.fg)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(Icons.Outlined.Insights, "Score", "${(report.takeScore * 100).toInt()}%", Modifier.weight(1f))
            StatTile(Icons.Outlined.Timer, "Time", clock(report.outMs - report.inMs), Modifier.weight(1f))
            StatTile(Icons.Outlined.Flag, "Issues", report.issues.size.toString(), Modifier.weight(1f),
                tone = if (report.issues.isEmpty()) Tone.SUCCESS else Tone.WARNING)
        }
        if (session.audioSummary.isNotEmpty()) Caption(session.audioSummary)
        var summary by remember(uri) { mutableStateOf("") }
        if (summary.isNotBlank()) Lede(summary)
        if (summarize != null && summary.isBlank()) GhostButton("Summarize take", {
            scope.launch {
                val facts = listOf(report.recommendation) + report.issues.map { "${it.code} at ${it.startMs} ms." }
                val order = summarize("Select up to three distinct fact indices for a take summary. Reply with comma-separated integers only. " +
                    facts.mapIndexed { i,f -> "$i $f" }.joinToString(" ").take(4000))
                summary = order?.split(",")?.mapNotNull { it.trim().toIntOrNull()?.let(facts::getOrNull) }
                    ?.distinct()?.take(3)?.joinToString(" ").orEmpty().ifBlank { report.recommendation }
            }
        }, Modifier.height(32.dp), color = Tokens.brand, icon = Icons.Outlined.AutoAwesome, inline = true)
    }

    if (uri != null) StudioExports(session, uri, report)

    if (report.scores.isNotEmpty()) GlassCard {
        SectionHeader("Scores", "${report.scores.size} measures")
        report.scores.forEach { (key,value) -> ScoreRow(humanize(key), value) }
    }

    if (report.issues.isNotEmpty()) GlassCard(spacing = 4.dp) {
        SectionHeader("Moments to check", "${report.issues.size} items")
        Spacer(Modifier.height(6.dp))
        report.issues.forEachIndexed { i, issue ->
            if (i > 0) Divider()
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.radiusLg))
                .clickable(enabled = player != null) { player?.seekTo(issue.startMs); player?.pause() }
                .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Badge(clock(issue.startMs), if (issue.severity == com.rehearsecam.contracts.Priority.CRITICAL) Tone.DANGER else Tone.BRAND)
                Column(Modifier.weight(1f)) {
                    Text(humanize(issue.code), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
                    issue.part?.let { Caption(humanize(it)) }
                }
                if (player != null) Icon(Icons.Outlined.PlayCircle, null, Modifier.size(20.dp), tint = Tokens.mutedFg)
            }
        }
    }

    if (uri != null) GlassCard {
        SectionHeader("Export", "Reframed by Solake")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Aspect.entries.forEach { aspect ->
                OutlineButton(if (aspect == Aspect.LANDSCAPE_16_9) "Export 16:9" else "Export 9:16", {
                    exporting = true
                    status = "Exporting"
                    scope.launch {
                        try {
                            exportTake(context,uri,report,aspect,solve = session::crops)
                            status = "Saved to Movies/Solake/Exports"
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = e.message ?: "Export failed" }
                        finally { exporting = false }
                    }
                }, Modifier.weight(1f), enabled = !exporting,
                    icon = if (aspect == Aspect.LANDSCAPE_16_9) Icons.Outlined.Crop169 else Icons.Outlined.CropPortrait)
            }
        }
        if (status.isNotEmpty()) Notice(status, tone = if (status.startsWith("Saved")) Tone.SUCCESS else Tone.NEUTRAL)
    }
}
