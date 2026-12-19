package com.rehearsecam.app

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.rehearsecam.app.ui.Caption
import com.rehearsecam.app.ui.OutlineButton
import com.rehearsecam.app.ui.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun StudioVideoLibrary() {
    val context = LocalContext.current
    val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val clips by produceState<List<Triple<Long, String, Long>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val fields = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED)
            context.contentResolver.query(videos, fields, "relative_path = ? AND is_pending = 0",
                arrayOf("Movies/Solake/Exports/"), "date_added DESC, _id DESC")?.use { cursor ->
                buildList {
                    while (size < 12 && cursor.moveToNext()) add(Triple(cursor.getLong(0), cursor.getString(1), cursor.getLong(2)))
                }
            }.orEmpty()
        }
    }
    var message by remember { mutableStateOf("") }
    Column {
        SectionHeader("Recent video exports", "On this phone")
        if (clips?.isEmpty() == true) Caption("Turn on Preview both formats before filming, or make a creator pack in Review.")
        clips.orEmpty().forEach { (id, name, added) ->
            val version = Version.entries.firstOrNull { name.startsWith("Solake-" + it.name.lowercase() + "-") }
            val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            OutlineButton(version?.let { it.label + " · " + date.format(java.util.Date(added * 1000)) } ?: name, {
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(ContentUris.withAppendedId(videos, id), "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { message = "Open the video from Movies/Solake/Exports." }
            }, compact = true)
        }
        if (message.isNotEmpty()) Text(message)
    }
}
