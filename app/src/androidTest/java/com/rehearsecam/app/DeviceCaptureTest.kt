package com.rehearsecam.app

import com.rehearsecam.export.exportTake

import android.Manifest
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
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

/** Acceptance test for the device track with the production engine and a real CameraX recording. */
class DeviceCaptureTest {
    @get:Rule(order = 0) val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private fun action(label: String) {
        val match = hasText(label) and hasClickAction() and isEnabled()
        ui.waitUntil(if (label == "Continue to setup") 120_000 else 60_000) {
            ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(match).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
    }

    // Opt-in screenshots and a camera clip for the offline demo kit.
    private fun demoFolder(): File? {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("demo") != "1") return null
        return File(ui.activity.getExternalFilesDir(null),"emulator-demo").apply { mkdirs() }
    }
    private fun demoShot(name: String) {
        val folder = demoFolder() ?: return
        ui.onNodeWithText("Solake").performScrollTo()
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        File(folder,"$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test fun volumeKeyTemporarilyTakesOverHandsFreeVoice() {
        action("Voice and text commands")
        fun waitForCaption(prefix: String, timeoutMs: Long = 30_000) = ui.waitUntil(timeoutMs) {
            ui.onAllNodes(hasText(prefix, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        // A clean AVD must install its language assets and initialize native inference first.
        waitForCaption("Listening for commands", timeoutMs = 180_000)
        fun volume(action: Int) = ui.runOnUiThread {
            ui.activity.dispatchKeyEvent(android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_VOLUME_UP))
        }
        volume(android.view.KeyEvent.ACTION_DOWN)
        try { waitForCaption("Release the button to finish") }
        finally { volume(android.view.KeyEvent.ACTION_UP) }
        waitForCaption("Listening for commands")
    }

    @Test fun rehearsalRecordingPlaybackLogAndDelete() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        val logDirectory = File(context.filesDir,"observations")
        val uriBefore = media(context)
        try {
            action("End session")
            demoShot("01-profile")
            action("Prepare shot")
            demoShot("02-preflight")
            action("Continue to setup")
            demoShot("03-setup")
            action("Rehearse")
            val controller = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            ui.waitUntil(90_000) { ui.runOnUiThread { controller.latest != null } }
            // The emulator has an empty virtual room. Supply a centred pose for verification only.
            fun pressWithPose(label: String) {
                val button = ui.onNode(hasText(label) and hasClickAction() and isEnabled()).performScrollTo()
                // The empty virtual room keeps producing frames. Inject the fixture and press the real button
                // in one UI callback so a blank camera frame cannot slip between them.
                button.performSemanticsAction(SemanticsActions.OnClick) { click ->
                    val frame = requireNotNull(controller.latest)
                    val pose = List(33) { i -> com.rehearsecam.contracts.Lm(.45f + (i % 2)*.1f,.32f+i*.011f) }
                    for (i in 0..30) controller.observe(frame.copy(tNanos = frame.tNanos - (30-i)*100_000_000L, pose = pose))
                    click()
                }
            }
            pressWithPose("Plan framing")
            pressWithPose("Verify new rehearsal")
            demoShot("04-armed")
            action("Start take")
            ui.waitUntil(60_000) { ui.onAllNodesWithText("Stop take").fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(90_000) { ui.runOnUiThread { controller.recordedMs >= 2200 } }
            demoShot("05-capture")
            action("Stop take")
            ui.waitUntil(60_000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(90_000) { ui.onAllNodes(hasText("Recorded audio ·",substring=true)).fetchSemanticsNodes().isNotEmpty() }
            demoShot("06-review")
            val uri = (media(context) - uriBefore).single()
            demoFolder()?.let { folder ->
                requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    File(folder,"take.mp4").outputStream().use(input::copyTo)
                }
            }
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context,uri)
                assertTrue(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() >= 1000)
                assertNotNull(retriever.getFrameAtTime(500_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
            } finally { retriever.release() }
            for (aspect in com.rehearsecam.contracts.Aspect.entries) {
                val portrait = aspect == com.rehearsecam.contracts.Aspect.VERTICAL_9_16
                val report = com.rehearsecam.contracts.TakeReport(emptyMap(),emptyList(),null,"",100,1200,0f)
                val exported = kotlinx.coroutines.runBlocking {
                    exportTake(context,uri,report,aspect) { _, w, h ->
                        val ratio = (if (portrait) 9f/16 else 16f/9) * h / w
                        val width = minOf(1f,ratio)*.6f
                        val height = minOf(1f,1f/ratio)*.6f
                        listOf(com.rehearsecam.contracts.CropKey(0,.4f,.5f,width,height,0f),
                            com.rehearsecam.contracts.CropKey(1_000_000_000,.6f,.5f,width,height,2f))
                    }
                }
                try {
                    val metadata = MediaMetadataRetriever()
                    try {
                        metadata.setDataSource(context,exported)
                        val frame = requireNotNull(metadata.getFrameAtTime(500_000))
                        assertEquals(portrait,frame.height > frame.width)
                        assertEquals(1080,minOf(frame.height,frame.width))
                        assertEquals(1920,maxOf(frame.height,frame.width))
                        assertTrue(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() in 800..1400)
                    } finally { metadata.release() }
                } finally { context.contentResolver.delete(exported,null,null) }
            }
            action("Another take")
            ui.onNodeWithText("Rehearse").assertExists()
            action("End session")
            val session = archive.sessions().single { row -> archive.takes(row.id).any { it.mediaUri == uri.toString() } }
            val log = File(logDirectory,"${session.id}.jsonl")
            val frames = ContractJson.decodeLines(log.readText())
            val take = archive.takes(session.id).single()
            assertTrue(archive.hasTakeLog(take.id))
            val captureFrames = ContractJson.decodeLines(File(logDirectory,"${take.id}.jsonl").readText())
            assertTrue(captureFrames.all { it.tNanos in 0..(take.durationMs+100)*1_000_000 })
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
            arrayOf("Pictures/Solake/"),null)?.use { it.count } ?: 0
        val before = count()
        try {
            action("End session")
            action("Strict ±2°")
            action("Relaxed ±8°")
            action("Travel")
            action("Prepare shot")
            action("Continue to setup")
            val controller = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            ui.waitUntil(90_000) { ui.runOnUiThread { controller.latest?.audio?.labels?.isNotEmpty() == true } }
            action("Voice and text commands")
            ui.onNode(hasSetTextAction()).performTextInput("A cinematic portrait. Keep the waterfall clear.")
            action("Run command")
            ui.waitUntil(30_000) { ui.onAllNodesWithTag("mark-region").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("mark-region").performScrollTo().performTouchInput {
                click(percentOffset(.2f,.2f)); click(percentOffset(.75f,.8f))
            }
            val protected = ui.runOnUiThread { controller.spec }
            assertEquals("cinematic",protected.style)
            assertFalse(protected.landscape)
            assertTrue(requireNotNull(protected.keepClear["waterfall"]).x1 > .7f)
            action("Camera controls")
            action("2×")
            action("Six photos")
            ui.waitUntil(90_000) { ui.onAllNodesWithText("Saved 6 photos").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(3, ui.runOnUiThread { controller.bestPhotos.size })
            assertEquals(before+6,count())
            val bestUri = ui.runOnUiThread { controller.bestPhotos.first().first.toString() }
            action("End session")
            archive.delete(archive.sessions().single { row -> archive.selectedPhotos(row.id).any { it.uri == bestUri } }.id)
            assertEquals(before,count())
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    @Test fun guidedTimerCanBeCancelledAndTheClipStopsAtRecordedDuration() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        val before = media(context)
        try {
            action("Plan my shot")
            action("Guide me")
            action("Waist up")
            action("After a delay")
            action("5 seconds")
            action("After a duration")
            ui.onNode(hasSetTextAction()).performTextInput("three seconds")
            action("Apply")
            action("Plan my shot")
            action("Start video timer")
            action("Cancel timer")
            action("Start video timer")
            ui.waitUntil(90_000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            val uri = (media(context) - before).single()
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(context,uri)
                val duration = requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                assertTrue("Timed clip lasted $duration ms",duration in 2400L..3600L)
                assertNotNull(reader.getFrameAtTime(1_000_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
            } finally { reader.release() }
            action("Another take")
            action("End session")
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    @Test fun unclearBriefAsksOnceAndAllowsSkippingOrDisarming() {
        val archive = SessionArchive(ui.activity.applicationContext)
        val existing = archive.sessions().map { it.id }.toSet()
        try {
            action("Plan my shot")
            ui.onNode(hasSetTextAction()).performTextInput("Film my footwork and stop when the song ends")
            action("Apply")
            ui.onNode(hasText("When should recording stop?",substring = true)).assertExists()
            action("Skip")
            action("When to start")
            action("When framed")
            action("Plan my shot")
            action("Wait for framing")
            action("Back to setup")
            action("Plan my shot")
            action("When to stop")
            action("Hold palm 3s")
            ui.onNode(hasText("Hold palm 3s to stop",substring = true)).assertExists()
            action("Undo")
            ui.onNode(hasText("Stop with button",substring = true)).assertExists()
            action("End session")
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    @Test fun photoTimerCanBeCancelledAndSavesTheRequestedLook() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val session = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
        try {
            action("Plan my shot")
            ui.onNode(hasSetTextAction()).performTextInput("A warm product photo on a timer")
            action("Apply")
            action("Plan my shot")
            action("Start photo timer")
            action("Cancel timer")
            assertNull(ui.runOnUiThread { session.studioPhoto })
            action("Start photo timer")
            ui.waitUntil(90000) { ui.runOnUiThread { session.studioPhoto != null } }
            val original = ui.runOnUiThread { session.studioPhoto!!.toString() }
            ui.waitUntil(20000) { archive.sessions().any { row ->
                val photos = archive.selectedPhotos(row.id)
                photos.any { it.uri == original } && photos.any { it.reasonsJson?.contains("Warm") == true }
            } }
            val row = archive.sessions().single { archive.selectedPhotos(it.id).any { p -> p.uri == original } }
            assertEquals(2,archive.selectedPhotos(row.id).size)
            action("End session")
            archive.delete(row.id)
        } finally { archive.close() }
    }

    @Test fun productBriefSavesPhotoAndAllowsAnImmediateVideo() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        try {
            action("Plan my shot")
            ui.onNode(hasSetTextAction()).performTextInput("An original landscape product photo of my watch on a table")
            action("Apply")
            ui.waitUntil(15000) { ui.onAllNodesWithText("Take photo").fetchSemanticsNodes().isNotEmpty() }
            action("Plan my shot")
            action("Select product")
            ui.onNodeWithTag("mark-region").performScrollTo().performTouchInput {
                click(percentOffset(.35f,.32f)); click(percentOffset(.68f,.70f))
            }
            val session = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            ui.waitUntil(90000) { ui.runOnUiThread { session.latest?.objectBox != null } }
            assertTrue(ui.runOnUiThread { session.latest?.pose == null && session.spec.tracksObject })
            action("Take photo")
            ui.waitUntil(90000) { ui.runOnUiThread { session.studioPhoto != null } }
            val saved = ui.runOnUiThread { session.studioPhoto!! }
            context.contentResolver.openInputStream(saved)!!.use { assertEquals(255,it.read()); assertEquals(216,it.read()) }
            val size = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver,saved)) { decoder,_,_ ->
                decoder.setTargetSampleSize(8)
            }
            try { assertTrue("Landscape JPEG in upright phone", size.width > size.height) } finally { size.recycle() }
            action("Video")
            action("Record video")
            ui.waitUntil(60000) { ui.runOnUiThread { session.recordedMs >= 1200 } }
            action("Stop take")
            ui.waitUntil(60000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(ui.runOnUiThread { session.report!!.issues.none { it.code == "LIMB_OUT" } })
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    private fun media(context: android.content.Context): Set<Uri> {
        val base = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        return buildSet {
            context.contentResolver.query(base,arrayOf("_id"),"relative_path=?",arrayOf("Movies/Solake/"),null)?.use {
                while (it.moveToNext()) add(android.content.ContentUris.withAppendedId(base,it.getLong(0)))
            }
        }
    }
}
