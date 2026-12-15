package com.rehearsecam.app

import android.Manifest
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.rule.GrantPermissionRule
import com.rehearsecam.contracts.ContractJson
import com.rehearsecam.data.SessionArchive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Acceptance test for the device track with the canned engine and a real CameraX recording. */
class DeviceCaptureTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun action(label: String) {
        val match = hasText(label) and hasClickAction() and isEnabled()
        ui.waitUntil(if (label == "Continue to setup") 120_000 else 60_000) {
            ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(match).performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test fun rehearsalRecordingPlaybackLogAndDelete() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        val logDirectory = File(context.filesDir,"observations")
        val uriBefore = media(context)
        try {
            action("Prepare shot")
            action("Continue to setup")
            action("Rehearse")
            ui.waitUntil(90_000) { logDirectory.listFiles().orEmpty().any {
                it.nameWithoutExtension !in existing && it.length() > 0
            } }
            action("Plan framing")
            action("Verify new rehearsal")
            action("Start take")
            ui.waitUntil(60_000) { ui.onAllNodesWithText("Stop take").fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(2000) // Record a decodable interval beyond the first keyframe.
            action("Stop take")
            ui.waitUntil(60_000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            val uri = (media(context) - uriBefore).single()
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context,uri)
                assertTrue(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() >= 1000)
                assertNotNull(retriever.getFrameAtTime(500_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
            } finally { retriever.release() }
            action("Another take")
            action("End session")
            val session = archive.sessions().single { it.id !in existing }
            val log = File(logDirectory,"${session.id}.jsonl")
            val frames = ContractJson.decodeLines(log.readText())
            assertTrue(frames.size > 1)
            assertEquals(frames,ContractJson.decodeLines(ContractJson.encodeLines(frames)))
            archive.delete(session.id)
            assertFalse(log.exists())
            assertFalse(media(context).contains(uri))
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    @Test fun sixPhotoBurstIsSavedAndRemovedWithItsSession() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        val photos = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        fun count(): Int = context.contentResolver.query(photos,arrayOf("_id"),"relative_path=?",
            arrayOf("Pictures/RehearseCam/"),null)?.use { it.count } ?: 0
        val before = count()
        try {
            action("Prepare shot")
            action("Continue to setup")
            action("Camera controls")
            action("2×")
            action("Six photos")
            ui.waitUntil(90_000) { ui.onAllNodesWithText("Saved 6 photos").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(before+6,count())
            action("End session")
            archive.delete(archive.sessions().single { it.id !in existing }.id)
            assertEquals(before,count())
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    private fun media(context: android.content.Context): Set<Uri> {
        val base = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        return buildSet {
            context.contentResolver.query(base,arrayOf("_id"),"relative_path=?",arrayOf("Movies/RehearseCam/"),null)?.use {
                while (it.moveToNext()) add(android.content.ContentUris.withAppendedId(base,it.getLong(0)))
            }
        }
    }
}
