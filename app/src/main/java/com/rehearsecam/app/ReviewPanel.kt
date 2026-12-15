package com.rehearsecam.app

import android.net.Uri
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
internal fun ReviewPanel(uri: Uri?, report: TakeReport) {
    val context = LocalContext.current
    val player = remember(uri) {
        uri?.let { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(it)); prepare() } }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    if (player != null) AndroidView(factory = { PlayerView(it) }, update = { it.player = player },
        modifier = Modifier.fillMaxWidth().height(210.dp))
    Text(report.recommendation)
    report.scores.forEach { (key,value) -> Text("${key.replace('_',' ')} · ${(100*value).toInt()}%") }
    report.issues.forEach { issue ->
        TextButton(onClick = { player?.seekTo(issue.startMs); player?.pause() }, enabled = player != null) {
            Text("${issue.startMs/1000f} s · ${issue.code.replace('_',' ')} ${issue.part.orEmpty()}")
        }
    }
}
