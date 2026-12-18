package com.rehearsecam.app

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Utterance
import com.rehearsecam.perception.PhotoAnalysis
import com.rehearsecam.perception.PhotoLook
import com.rehearsecam.perception.PhotoLooks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** After a photo: previews every look, picks one for the scene, checks the background and saves an edited copy. */
@Composable
internal fun PhotoStudio(uri: Uri, controls: CameraControls, language: Lang, shot: com.rehearsecam.contracts.ShotSpec) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember(uri) { mutableStateOf(false) }
    val analysis by produceState<PhotoAnalysis?>(null, uri) {
        value = withContext(Dispatchers.Default) {
            try { com.rehearsecam.perception.analyzePhoto(context.applicationContext, uri, !shot.tracksObject && shot.keepClear.isEmpty()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("PhotoStudio", "Photo analysis failed", e); failed = true; null }
        }
    }
    var look by remember(uri) { mutableStateOf<PhotoLook?>(null) }
    var blur by remember(uri) { mutableStateOf(false) }
    var saving by remember(uri) { mutableStateOf(false) }
    var saved by remember(uri) { mutableStateOf("") }
    val result = analysis
    LaunchedEffect(result) {
        val advice = result?.advice ?: return@LaunchedEffect
        look = PhotoLooks.all.find { it.name == shot.look } ?: if (shot.tracksObject) PhotoLooks.ORIGINAL else advice.look
        blur = advice.suggestBlur && result.blurredPreview != null
        // Advice is written in English, so it is spoken only in an English session.
        if (language == Lang.EN && !shot.tracksObject) controls.say?.invoke(Utterance(listOfNotNull("Photo saved.", advice.background ?: advice.lookReason)
            .joinToString(" "), Priority.INFO, "PHOTO_ADVICE"))
    }
    GlassCard(spacing = 12.dp) {
        val suggestion = if (shot.tracksObject) PhotoLooks.ORIGINAL else result?.advice?.look
        SectionHeader("Photo studio", suggestion?.name?.let { "Suggested: $it" })
        if (result == null) {
            Caption(if (failed) "Couldn't analyse this photo." else "Checking light, colour and background…")
            return@GlassCard
        }
        val chosen = look ?: result.advice.look
        val base = if (blur && result.blurredPreview != null) result.blurredPreview!! else result.preview
        val ratio = result.preview.width.toFloat() / result.preview.height
        Image(base.asImageBitmap(), "Edited photo preview",
            Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(ratio.coerceIn(.5f, 2f), matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(Tokens.radiusSm + 2.dp)).align(Alignment.CenterHorizontally),
            contentScale = ContentScale.Fit, colorFilter = ColorFilter.colorMatrix(ColorMatrix(chosen.matrix)))
        Caption(if (shot.tracksObject) "Original preserves the product colours." else if (shot.look == chosen.name) "Your selected look" else result.advice.lookReason, color = Tokens.fg)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PhotoLooks.all.forEach { option ->
                val selected = option === chosen
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clickable { look = option; saved = "" }) {
                    Image(base.asImageBitmap(), option.name,
                        Modifier.size(64.dp).clip(RoundedCornerShape(Tokens.radiusLg))
                            .border(BorderStroke(2.dp, if (selected) Tokens.brand else Color.Transparent), RoundedCornerShape(Tokens.radiusLg)),
                        contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(option.matrix)))
                    Text(option.name,
                        style = MaterialTheme.typography.labelSmall, color = if (selected) Tokens.fg else Tokens.mutedFg)
                }
            }
        }
        result.advice.background?.let { Notice(it, tone = Tone.WARNING) }
        if (result.blurredPreview != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Blur background", style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
                Caption("Keeps you sharp and softens the clutter behind you")
            }
            BrandSwitch(blur) { blur = it; saved = "" }
        }
        PrimaryButton(if (saving) "Saving…" else "Save edited copy", {
            saving = true
            scope.launch {
                saved = try {
                    withContext(Dispatchers.Default) {
                        com.rehearsecam.perception.saveEditedPhoto(context.applicationContext, uri, chosen, blur, result)
                    }
                    "Saved to Pictures/Solake. The original is kept."
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { e.message ?: "Could not save the photo" }
                saving = false
            }
        }, enabled = !saving)
        if (saved.isNotBlank()) Caption(saved)
    }
}
