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

    // Live analysis keeps producing frames. Drive Compose explicitly while waiting for real CameraX events.
    @org.junit.Before fun controlPreviewClock() { ui.mainClock.autoAdvance = false }

    private fun waitFor(timeout: Long, condition: () -> Boolean) {
        ui.waitUntil(timeout) {
            ui.mainClock.advanceTimeBy(64)
            condition()
        }
    }

    private fun action(label: String) {
        android.util.Log.i("SolakeTest", "Press $label")
        val match = (hasText(label) or hasContentDescription(label)) and hasClickAction() and isEnabled()
        waitFor(if (label == "Continue") 120_000 else 60_000) {
            ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onAllNodes(match).onLast().performSemanticsAction(SemanticsActions.OnClick)
        ui.mainClock.advanceTimeBy(64)
    }

    private fun resetSession() {
        action("Settings")
        action("Start a new session")
    }

    // Opt-in screenshots and a camera clip for the offline demo kit.
    private fun demoFolder(): File? {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("demo") != "1") return null
        return File(ui.activity.getExternalFilesDir(null),"emulator-demo").apply { mkdirs() }
    }
    private fun demoShot(name: String) {
        val folder = demoFolder() ?: return
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        File(folder,"$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
    }

    @Test fun formatPreviewAndTableDetailAreReachableFromTheCamera() {
        action("Tabletop")
        action("Studio tools")
        ui.onNodeWithText("Choose a reference").assertExists()
        action("Mark ingredient or dish")
        val region = ui.onNodeWithTag("mark-region")
        region.performTouchInput { click(percentOffset(.32f,.3f)); click(percentOffset(.61f,.52f)) }
        val session = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
        waitFor(10_000) { ui.runOnUiThread { session.spec.objectRegion != null } }
        action("Studio tools")
        ui.onNode(isToggleable()).performSemanticsAction(SemanticsActions.OnClick)
        action("Check my widest move")
        waitFor(20_000) { ui.runOnUiThread { !session.checkingMovement && session.moveCheck.isNotEmpty() } }
    }

    @Test fun plannedThumbStartArmsAndBothFormatsSaveToStudio() {
        action("Studio tools")
        ui.onNode(isToggleable()).performSemanticsAction(SemanticsActions.OnClick)
        action("Back to camera")
        action("Describe your shot")
        ui.onNode(hasSetTextAction()).performTextInput("when I show thumb, start after 3 seconds and when palm is shown, stop it")
        action("Apply")
        waitFor(10_000) { ui.onAllNodes(hasText("Start 3s after thumbs-up", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        action("Arm thumbs-up start")
        ui.onAllNodesWithText("Hold a thumbs-up to start").onFirst().assertExists()
        // The virtual camera has no hands. Use the armed screen's explicit manual override.
        action("Record now")
        val session = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
        waitFor(120_000) { ui.runOnUiThread { session.recordedMs >= 1200 } }
        waitFor(45_000) {
            listOf("16:9", "9:16").all { label ->
                ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
        }
        action("Stop recording")
        waitFor(120_000) { ui.runOnUiThread { session.savedVersions.size == 2 || session.versionErrors.isNotEmpty() } }
        val cuts = ui.runOnUiThread { session.savedVersions.toMap() }
        val context = ui.activity.applicationContext
        try {
            assertEquals(ui.runOnUiThread { session.versionErrors.toString() }, setOf(Version.WIDE, Version.VERTICAL), cuts.keys)
            for ((version, saved) in cuts) {
                val info = kotlinx.coroutines.runBlocking { com.rehearsecam.export.videoInfo(context, saved.uri) }
                assertEquals(version == Version.VERTICAL, info.height > info.width)
            }
            action("Another take")
            action("Open studio")
            waitFor(10_000) { ui.onAllNodes(hasText("Vertical reel ·", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        } finally { cuts.values.forEach { context.contentResolver.delete(it.uri, null, null) } }
    }

    @Test fun volumeKeyTemporarilyTakesOverHandsFreeVoice() {
        action("Settings")
        fun waitForCaption(prefix: String, timeoutMs: Long = 30_000) = waitFor(timeoutMs) {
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
            resetSession()
            demoShot("01-profile")
            action("Settings")
            action("Camera checks")
            demoShot("02-preflight")
            action("Continue")
            demoShot("03-setup")
            action("Rehearse")
            val controller = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            waitFor(90_000) { ui.runOnUiThread { controller.latest != null } }
            action("Plan framing")
            action("Check rehearsal")
            // The emulator films an empty room. Exercise the same skip path a creator can choose.
            if (ui.runOnUiThread { controller.state == com.rehearsecam.contracts.SessionState.ARMED }) {
                demoShot("04-armed")
                action("Start take")
            } else {
                assertEquals(com.rehearsecam.contracts.SessionState.REHEARSAL, ui.runOnUiThread { controller.state })
                action("Skip and record")
            }
            waitFor(60_000) { ui.onAllNodesWithContentDescription("Stop recording").fetchSemanticsNodes().isNotEmpty() }
            waitFor(90_000) { ui.runOnUiThread { controller.recordedMs >= 2200 } }
            waitFor(90_000) {
                ui.onAllNodes(hasText("Say “stop recording” or tap stop")).fetchSemanticsNodes().isNotEmpty()
            }
            demoShot("05-capture")
            action("Stop recording")
            waitFor(60_000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            waitFor(90_000) { ui.onAllNodes(hasText("Recorded audio ·",substring=true)).fetchSemanticsNodes().isNotEmpty() }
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
            // Virtual cameras can leave a long gap after the first frame. Trim from a real sample.
            val extractor = android.media.MediaExtractor()
            val trimStart = try {
                extractor.setDataSource(context, uri, null)
                extractor.selectTrack((0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true
                })
                if (extractor.advance()) extractor.sampleTime / 1000 else 0L
            } finally { extractor.release() }
            for (aspect in com.rehearsecam.contracts.Aspect.entries) {
                val portrait = aspect == com.rehearsecam.contracts.Aspect.VERTICAL_9_16
                val report = com.rehearsecam.contracts.TakeReport(emptyMap(),emptyList(),null,"",trimStart,trimStart + 1100,0f)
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
            val pack = listOf(Version.WIDE, Version.VERTICAL, Version.PROMO, Version.COVER)
            try {
                action("Make creator pack")
                waitFor(120_000) { ui.runOnUiThread { controller.exportingVersion == null &&
                    pack.all { it in controller.savedVersions || it in controller.versionErrors } } }
                val versions = ui.runOnUiThread { controller.savedVersions.toMap() }
                assertEquals(ui.runOnUiThread { controller.versionErrors.toString() }, pack.toSet(), versions.keys)
                val vertical = kotlinx.coroutines.runBlocking {
                    com.rehearsecam.export.videoInfo(context, versions.getValue(Version.VERTICAL).uri)
                }
                assertTrue(vertical.height > vertical.width)
                waitFor(10_000) { ui.onAllNodesWithText("Make creator pack").fetchSemanticsNodes().isNotEmpty() }
                ui.onNodeWithText("Make creator pack").assertIsNotEnabled()
            } finally {
                ui.runOnUiThread { controller.savedVersions.values.map { it.uri }.distinct() }
                    .filter { it != uri }.forEach { context.contentResolver.delete(it,null,null) }
            }
            action("Another take")
            ui.onNodeWithText("Rehearse").assertExists()
            resetSession()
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
            resetSession()
            action("Settings")
            action("Strict ±2°")
            action("Relaxed ±8°")
            action("Close settings")
            action("Photo")
            action("Settings")
            action("Camera checks")
            action("Continue")
            val controller = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            waitFor(90_000) { ui.runOnUiThread { controller.latest?.audio?.labels?.isNotEmpty() == true } }
            action("Settings")
            ui.onNode(hasSetTextAction()).performTextInput("A cinematic portrait. Keep the waterfall clear.")
            action("Run")
            if (ui.runOnUiThread { controller.plannerOpen }) action("Mark waterfall in camera")
            waitFor(30_000) { ui.onAllNodesWithTag("mark-region").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithTag("mark-region").performTouchInput {
                click(percentOffset(.2f,.2f)); click(percentOffset(.75f,.8f))
            }
            waitFor(15000) { ui.runOnUiThread { controller.spec.keepClear.containsKey("waterfall") } }
            val protected = ui.runOnUiThread { controller.spec }
            assertEquals("cinematic",protected.style)
            assertFalse(protected.landscape)
            assertTrue(requireNotNull(protected.keepClear["waterfall"]).x1 > .7f)
            action("2")
            action("Settings")
            action("Six photos")
            waitFor(90_000) { ui.runOnUiThread { controller.bestPhotos.size == 3 } }
            action("Close settings")
            assertEquals(3, ui.runOnUiThread { controller.bestPhotos.size })
            assertEquals(before+6,count())
            val bestUri = ui.runOnUiThread { controller.bestPhotos.first().first.toString() }
            resetSession()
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
            action("Describe your shot")
            action("Guide me")
            action("Waist up")
            action("After a delay")
            action("5 seconds")
            action("After a duration")
            ui.onNode(hasSetTextAction()).performTextInput("three seconds")
            action("Apply")
            action("Done")
            action("Start video timer")
            action("Cancel timer")
            action("Start video timer")
            waitFor(90_000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
            val uri = (media(context) - before).single()
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(context,uri)
                val duration = requireNotNull(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)).toLong()
                assertTrue("Timed clip lasted $duration ms",duration in 2400L..3600L)
                assertNotNull(reader.getFrameAtTime(1_000_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC))
            } finally { reader.release() }
            action("Another take")
            resetSession()
        } finally {
            archive.sessions().filter { it.id !in existing }.forEach { archive.delete(it.id) }
            archive.close()
        }
    }

    @Test fun unclearBriefAsksOnceAndAllowsSkippingOrDisarming() {
        val archive = SessionArchive(ui.activity.applicationContext)
        val existing = archive.sessions().map { it.id }.toSet()
        try {
            action("Describe your shot")
            ui.onNode(hasSetTextAction()).performTextInput("Film my footwork and stop when the song ends")
            action("Apply")
            ui.onNode(hasText("When should recording stop?",substring = true)).assertExists()
            action("Skip")
            action("When to start")
            action("When framed")
            action("Done")
            action("Wait for framing")
            action("Cancel")
            action("Describe your shot")
            action("When to stop")
            action("Hold palm 3s")
            ui.onNode(hasText("Hold palm 3s to stop",substring = true)).assertExists()
            action("Undo")
            ui.onNode(hasText("Stop with button",substring = true)).assertExists()
            action("Done")
            resetSession()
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
            action("Describe your shot")
            ui.onNode(hasSetTextAction()).performTextInput("A warm product photo on a timer")
            action("Apply")
            action("Done")
            action("Start photo timer")
            action("Cancel timer")
            assertNull(ui.runOnUiThread { session.studioPhoto })
            action("Start photo timer")
            waitFor(90000) { ui.runOnUiThread { session.studioPhoto != null } }
            val original = ui.runOnUiThread { session.studioPhoto!!.toString() }
            waitFor(20000) { archive.sessions().any { row ->
                val photos = archive.selectedPhotos(row.id)
                photos.any { it.uri == original } && photos.any { it.reasonsJson?.contains("Warm") == true }
            } }
            val row = archive.sessions().single { archive.selectedPhotos(it.id).any { p -> p.uri == original } }
            assertEquals(2,archive.selectedPhotos(row.id).size)
            resetSession()
            archive.delete(row.id)
        } finally { archive.close() }
    }

    @Test fun productBriefSavesPhotoAndAllowsAnImmediateVideo() {
        val context = ui.activity.applicationContext
        val archive = SessionArchive(context)
        val existing = archive.sessions().map { it.id }.toSet()
        try {
            action("Describe your shot")
            ui.onNode(hasSetTextAction()).performTextInput("An original landscape product photo of my watch on a table")
            action("Apply")
            action("Done")
            waitFor(60000) { ui.onAllNodesWithContentDescription("Take photo").fetchSemanticsNodes().isNotEmpty() }
            action("Select product")
            ui.onNodeWithTag("mark-region").performTouchInput {
                click(percentOffset(.35f,.32f)); click(percentOffset(.68f,.70f))
            }
            val session = ui.runOnUiThread { androidx.lifecycle.ViewModelProvider(ui.activity)[SessionController::class.java] }
            waitFor(90000) { ui.runOnUiThread { session.latest?.objectBox != null } }
            assertTrue(ui.runOnUiThread { session.latest?.pose == null && session.spec.tracksObject })
            action("Take photo")
            waitFor(90000) { ui.runOnUiThread { session.studioPhoto != null } }
            val saved = ui.runOnUiThread { session.studioPhoto!! }
            context.contentResolver.openInputStream(saved)!!.use { assertEquals(255,it.read()); assertEquals(216,it.read()) }
            val size = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver,saved)) { decoder,_,_ ->
                decoder.setTargetSampleSize(8)
            }
            try { assertTrue("Landscape JPEG in upright phone", size.width > size.height) } finally { size.recycle() }
            action("Video")
            action("Record video")
            waitFor(60000) { ui.runOnUiThread { session.recordedMs >= 1200 } }
            action("Stop recording")
            waitFor(60000) { ui.onAllNodesWithText("Another take").fetchSemanticsNodes().isNotEmpty() }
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
