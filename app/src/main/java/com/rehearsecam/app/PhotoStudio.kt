package com.rehearsecam.app

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Utterance
import com.rehearsecam.perception.Adjustment
import com.rehearsecam.perception.PhotoAnalysis
import com.rehearsecam.perception.PhotoEdit
import com.rehearsecam.perception.PhotoEditor
import com.rehearsecam.perception.PhotoLooks
import com.rehearsecam.perception.orientationCuts
import com.rehearsecam.perception.renderEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** After a photo: one-tap touch-up, sliders, filters and background blur, previewed live and saved as a copy. */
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
    var look by remember(uri) { mutableStateOf(PhotoLooks.all.find { it.name == shot.look } ?: PhotoLooks.ORIGINAL) }
    var edit by remember(uri) { mutableStateOf(PhotoEdit()) }
    var item by remember(uri) { mutableStateOf(Adjustment.BRIGHTNESS) }
    var adjusting by remember(uri) { mutableStateOf(false) }
    var comparing by remember(uri) { mutableStateOf(false) }
    var blur by remember(uri) { mutableStateOf(false) }
    var saving by remember(uri) { mutableStateOf(false) }
    var saved by remember(uri) { mutableStateOf("") }
    val result = analysis
    LaunchedEffect(result) {
        val advice = result?.advice ?: return@LaunchedEffect
        // Advice is written in English, so it is spoken only in an English session.
        if (language == Lang.EN && !shot.tracksObject) controls.say?.invoke(Utterance("Photo saved. " +
            (advice.background ?: PhotoEditor.describe(result.touchUp)), Priority.INFO, "PHOTO_ADVICE"))
    }
    val base = if (blur && result?.blurredPreview != null) result.blurredPreview else result?.preview
    // Rendered by the same code as the saved copy, so the preview is what gets saved.
    val rendered by produceState<Bitmap?>(null, base, edit, look) {
        val source = base ?: return@produceState
        value = withContext(Dispatchers.Default) { renderEdit(source, edit, look) }
    }
    val cuts by produceState(emptyList<Bitmap>(), rendered, shot.bothOrientations) {
        val image = rendered
        value = if (image == null || !shot.bothOrientations) emptyList()
            else withContext(Dispatchers.Default) { orientationCuts(image, result) }
    }
    GlassCard(spacing = 12.dp) {
        val suggestion = if (shot.tracksObject) PhotoLooks.ORIGINAL else result?.advice?.look
        SectionHeader("Photo studio", if (result == null) null else if (comparing) "Original" else "Hold photo to compare")
        if (result == null || base == null) {
            Caption(if (failed) "Couldn't analyse this photo." else "Checking light, colour and background…")
            return@GlassCard
        }
        val ratio = result.preview.width.toFloat() / result.preview.height
        Image((if (comparing) result.preview else rendered ?: base).asImageBitmap(), if (comparing) "Original photo" else "Edited photo preview",
            Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(ratio.coerceIn(.5f, 2f), matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(Tokens.radiusSm + 2.dp)).align(Alignment.CenterHorizontally)
                .pointerInput(uri) { detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false }) },
            contentScale = ContentScale.Fit)
        Caption(PhotoEditor.describe(result.touchUp), color = Tokens.fg)
        val touched = edit == result.touchUp && !edit.isNeutral
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(if (touched) "Undo touch-up" else "Touch up", {
                edit = if (touched) PhotoEdit() else result.touchUp
                saved = ""
            }, Modifier.weight(1f), enabled = !result.touchUp.isNeutral)
            OutlineButton(if (adjusting) "Hide sliders" else "Adjust", { adjusting = !adjusting }, Modifier.weight(1f))
        }
        if (adjusting) {
            OptionStrip(Adjustment.entries.map { it.label }, item.label, changed = edit.values.keys.map { it.label }.toSet()) { label ->
                item = Adjustment.entries.first { it.label == label }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Slider(edit[item], { edit = edit.with(item, it); saved = "" }, Modifier.weight(1f)
                    .semantics { contentDescription = item.label }, valueRange = item.min..1f,
                    colors = SliderDefaults.colors(thumbColor = Tokens.fg, activeTrackColor = Tokens.fg, inactiveTrackColor = Tokens.muted))
                Text("${(edit[item]*100).roundToInt()}", Modifier.width(36.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = Tokens.fg)
            }
            if (!edit.isNeutral) GhostButton("Reset adjustments", { edit = PhotoEdit(); saved = "" })
        }
        Text("Filter", style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PhotoLooks.all.forEach { option ->
                val selected = option === look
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
        Caption(when {
            shot.tracksObject -> "Original preserves the product colours."
            look === suggestion -> result.advice.lookReason
            else -> "Suggested filter: ${suggestion?.name}"
        })
        if (cuts.size == 2) {
            Text("Vertical and horizontal", style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                cuts.forEachIndexed { i, cut ->
                    Image(cut.asImageBitmap(), if (i == 0) "9:16" else "16:9",
                        Modifier.weight(if (i == 0) .36f else .64f).aspectRatio(if (i == 0) 9f/16 else 16f/9)
                            .clip(RoundedCornerShape(Tokens.radiusMd)), contentScale = ContentScale.Crop)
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
        val chosen = look
        val adjustments = edit
        PrimaryButton(if (saving) "Saving…" else "Save edited copy", {
            saving = true
            scope.launch {
                saved = try {
                    withContext(Dispatchers.Default) {
                        com.rehearsecam.perception.saveEditedPhoto(context.applicationContext, uri, chosen, blur, result,
                            adjustments, shot.bothOrientations)
                    }
                    if (shot.bothOrientations) "Saved the photo, vertical and horizontal to Pictures/Solake. The originals are kept."
                    else "Saved to Pictures/Solake. The original is kept."
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { e.message ?: "Could not save the photo" }
                saving = false
            }
        }, enabled = !saving && (blur || !adjustments.isNeutral || chosen !== PhotoLooks.ORIGINAL))
        if (saved.isNotBlank()) Caption(saved)
    }
}

/** One row of choices that scrolls sideways. [changed] options carry a dot so moved sliders are easy to find. */
@Composable
internal fun OptionStrip(options: List<String>, selected: String, enabled: Boolean = true, changed: Set<String> = emptySet(),
    choose: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val on = option == selected
            val shape = RoundedCornerShape(Tokens.radiusMd)
            Text(if (option in changed) "$option •" else option,
                Modifier.clip(shape).background(if (on) Tokens.primary else Color.Transparent)
                    .border(1.dp, if (on) Tokens.primary else Tokens.border, shape)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { choose(option) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelMedium, color = if (on) Tokens.onPrimary else Tokens.fg)
        }
    }
}
