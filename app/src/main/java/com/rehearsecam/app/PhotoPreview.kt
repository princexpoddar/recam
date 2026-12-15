package com.rehearsecam.app

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rehearsecam.app.ui.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PhotoPreview(uri: Uri, reason: String) {
    val resolver = LocalContext.current.contentResolver
    val thumb by produceState<android.graphics.Bitmap?>(null,uri) {
        value = withContext(Dispatchers.IO) {
            try { resolver.loadThumbnail(uri,android.util.Size(160,160),null) } catch (_: java.io.IOException) { null }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(Tokens.radiusLg)).background(Tokens.muted)) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Text(reason, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = Tokens.mutedFg)
    }
}
