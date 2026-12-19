package com.rehearsecam.app

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.rehearsecam.contracts.TakeReport
import com.rehearsecam.engine.DefaultEngine
import com.rehearsecam.export.videoInfo
import com.rehearsecam.perception.readReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StudioMediaTest {
    @Test fun danceTakeProducesPlayableFootworkAndStudioEdits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.getExternalFilesDir(null), "solake-studio-source.mp4")
        org.junit.Assume.assumeTrue("Requires a full-body dance fixture", file.isFile)
        val source = Uri.fromFile(file)
        val size = videoInfo(context, source)
        val report = TakeReport(emptyMap(), emptyList(), null, "", 0L, size.durationMs, 1f)
        val reference = readReference(context, source)
        assertTrue(reference.frames.any { it.pose?.size == 33 && !it.image.isRecycled })
        val session = SessionController(DefaultEngine())
        for (version in listOf(Version.FEET, Version.EDIT)) {
            val edit = makeVersion(context, session, source, report, version)
            try {
                val output = videoInfo(context, edit.uri)
                assertEquals(size.width, output.width)
                assertEquals(size.height, output.height)
                assertTrue(kotlin.math.abs(output.durationMs - size.durationMs) < 200)
            } finally { context.contentResolver.delete(edit.uri,null,null) }
        }
    }

    @Test fun videoReferenceCoverPhotoReferenceAndSafeVerticalClip() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val file = File.createTempFile("studio-source-", ".mp4", context.cacheDir)
        val created = mutableListOf<Uri>()
        try {
            instrumentation.context.assets.open("reframe-bars.mp4").use { input ->
                file.outputStream().use(input::copyTo)
            }
            val uri = Uri.fromFile(file)
            val source = videoInfo(context, uri)
            val video = readReference(context, uri)
            assertTrue(video.durationMs > 0 && video.frames.size in 2..8)
            assertTrue(video.frames.zipWithNext().all { (a, b) -> a.atMs < b.atMs })
            val report = TakeReport(emptyMap(), emptyList(), null, "", 0, source.durationMs, 1f)
            val session = SessionController(DefaultEngine())
            val cover = makeVersion(context, session, uri, report, Version.COVER).uri.also(created::add)
            val image = context.contentResolver.openInputStream(cover)!!.use(BitmapFactory::decodeStream)
            assertTrue(image.width > image.height)
            image.recycle()
            val photo = readReference(context, cover)
            assertEquals(1, photo.frames.size)
            assertEquals(0L, photo.durationMs)
            val cut = makeVersion(context, session, uri, report, Version.PROMO)
            created += cut.uri
            // The bars clip has nobody in it: the crop still fills the vertical frame instead of adding borders.
            val strip = android.media.MediaMetadataRetriever().run {
                try { setDataSource(context, cut.uri); requireNotNull(getFrameAtTime(0)) } finally { release() }
            }
            val edges = listOf(strip.height/40, strip.height*39/40).flatMap { y -> (1..9).map { strip.getPixel(strip.width*it/10, y) } }
            assertTrue(edges.any { android.graphics.Color.luminance(it) > .02f })
            strip.recycle()
            val same = makeVersion(context, session, uri, report, Version.WIDE)
            created += same.uri
            assertNotEquals(uri, same.uri)
            assertEquals(source.width, videoInfo(context, same.uri).width)
            val exported = videoInfo(context, cut.uri)
            assertTrue(exported.height > exported.width)
            assertTrue(kotlin.math.abs(exported.durationMs - source.durationMs) < 200)
            try {
                makeVersion(context, session, uri, report, Version.FEET)
                fail("A clip without a person cannot supply footwork")
            } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("feet")) }
        } finally {
            created.forEach { context.contentResolver.delete(it, null, null) }
            file.delete()
        }
    }
}
