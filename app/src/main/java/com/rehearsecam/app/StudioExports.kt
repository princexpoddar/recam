package com.rehearsecam.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rehearsecam.app.ui.*
import com.rehearsecam.contracts.*
import com.rehearsecam.export.copyVideo
import com.rehearsecam.export.exportVersion
import com.rehearsecam.export.videoInfo
import com.rehearsecam.perception.PhotoLooks
import com.rehearsecam.perception.saveVideoCover
import kotlinx.coroutines.*
import kotlin.math.abs

internal enum class Version(val label: String) {
    WIDE("Landscape tutorial"), VERTICAL("Vertical reel"), PROMO("Short promo"),
    COVER("Cover photo"), FEET("Footwork close-up"), EDIT("Studio edit")
}

internal data class SavedVersion(val uri: Uri, val note: String)

internal suspend fun makeVersion(context: Context, session: SessionController, uri: Uri,
    report: TakeReport, version: Version): SavedVersion {
    val info = videoInfo(context, uri)
    require(info.durationMs > 0) { "The take contains no video." }
    val source = info.width.toFloat() / info.height
    val shot = session.reviewedSpec
    val full = report.copy(inMs = 0, outMs = info.durationMs)
    val aspect = when (version) {
        Version.WIDE -> Aspect.LANDSCAPE_16_9
        Version.VERTICAL, Version.PROMO -> Aspect.VERTICAL_9_16
        else -> if (source > 1f) Aspect.LANDSCAPE_16_9 else Aspect.VERTICAL_9_16
    }
    val ratio = if (aspect == Aspect.LANDSCAPE_16_9) 16f/9 else 9f/16
    val look = PhotoLooks.all.find { it.name == session.versionLook }?.takeIf { it != PhotoLooks.ORIGINAL }
    if (look == null && version in listOf(Version.WIDE, Version.VERTICAL) && abs(source - ratio) < .01f)
        return SavedVersion(copyVideo(context, uri, "Solake-${version.name.lowercase()}"), "Full recording, saved to Movies/Solake/Exports")
    val (frames, offset) = session.editFrames(context, uri)
    val highlight = if (version == Version.PROMO || version == Version.COVER) withContext(Dispatchers.Default) {
        CreativeCuts.highlight(report, info.durationMs, frames, offset)
    } else 0L until info.durationMs
    if (version == Version.COVER) {
        val time = withContext(Dispatchers.Default) { CreativeCuts.coverTime(highlight, frames, offset) }
        return SavedVersion(saveVideoCover(context, uri, time, look), "Saved to Pictures/Solake")
    }
    val detail = version == Version.FEET || version == Version.EDIT
    val clip = if (version == Version.PROMO) full.copy(inMs = highlight.first, outMs = highlight.last + 1) else full
    val (path, cropped) = withContext(Dispatchers.Default) {
        if (detail) {
            val style = if (version == Version.FEET) CutStyle.FEET else CutStyle.STUDIO
            val keys = CreativeCuts.plan(frames, offset, source, style)
            require(keys.isNotEmpty()) { if (version == Version.FEET)
                "Need a clear view of both feet for a close-up." else "No sustained face, hands or marked detail in this take." }
            keys to false
        } else {
            val keys = CreativeCuts.follow(frames, offset, ratio, source, shot.tracksObject)
            val origin = (frames.firstOrNull()?.tNanos ?: 0L) - offset
            val used = frames.indices.filter { (frames[it].tNanos-origin)/1_000_000 in clip.inMs..clip.outMs }
            val shift = keys.size - frames.size
            val outside = used.count { i ->
                CreativeCuts.subject(frames[i], shot.tracksObject)?.let { !CreativeCuts.fits(it, keys[i+shift]) } == true
            }
            keys to (outside > used.size/10)
        }
    }
    val output = exportVersion(context, uri, clip, aspect, "Solake-${version.name.lowercase()}",
        nativeAspect = detail, look = look?.matrix) { _, _, _ -> path }
    return SavedVersion(output, if (cropped) "Cropped to fill the screen. Parts of you are outside this shape; step back to fit more."
        else "Saved to Movies/Solake/Exports")
}

@Composable
internal fun StudioExports(session: SessionController, uri: Uri, report: TakeReport) {
    val context = LocalContext.current
    val saved = session.savedVersions
    val reasons = session.versionErrors
    val busy = session.exportingVersion
    fun save(versions: List<Version>) = session.saveVersions(context, uri, report, versions)
    fun open(version: Version, result: SavedVersion) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(result.uri,
            if (version == Version.COVER) "image/jpeg" else "video/mp4")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(intent) }
        catch (_: android.content.ActivityNotFoundException) { reasons[version] = "Open this file in your gallery." }
    }
    val pack = listOf(Version.WIDE, Version.VERTICAL, Version.PROMO, Version.COVER)
    GlassCard {
        SectionHeader("One take, every cut", "Saved on this phone")
        Caption("Keep the original. Make a wide tutorial, vertical reel, up to 15 seconds of promo and a cover.")
        Text("Filter", style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
        OptionStrip(PhotoLooks.all.map { it.name }, session.versionLook, enabled = busy == null) { session.chooseVersionLook(it) }
        PrimaryButton(busy?.let { "Making ${it.label.lowercase()}…" } ?: "Make creator pack",
            { save(pack) }, enabled = busy == null && !pack.all(saved::containsKey))
        if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (saved[Version.VERTICAL] != null || saved[Version.WIDE] != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple(Version.VERTICAL, "9:16", .36f), Triple(Version.WIDE, "16:9", .64f)).forEach { (version, label, weight) ->
                val cut = saved[version]
                if (cut == null) Spacer(Modifier.weight(weight)) else CutPreview(cut.uri, label, Modifier.weight(weight)
                    .clickable(onClickLabel = "Open ${version.label.lowercase()}") { open(version, cut) })
            }
        }
        Caption("Footwork needs both feet visible. Studio edit cuts between visible faces, moving hands and a table detail you mark before filming.")
        for (version in Version.entries) {
            val result = saved[version]
            if (result != null) {
                GhostButton("Open ${version.label.lowercase()}", { open(version, result) })
                Caption(result.note)
            } else OutlineButton(version.label, { save(listOf(version)) }, enabled = busy == null, compact = true)
            reasons[version]?.let { Caption(it) }
        }
    }
}
