package com.rehearsecam.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Matrix
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.*
import com.rehearsecam.contracts.*
import kotlinx.coroutines.*
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CropMotion(private val keys: List<CropKey>, private val trimMs: Long,
    private val sourceAspect: Float) : MatrixTransformation {
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val t = keys.first().tNanos + trimMs * 1_000_000 + presentationTimeUs * 1000
        val index = keys.binarySearchBy(t) { it.tNanos }
        val left = if (index >= 0) index else (-index - 2).coerceAtLeast(0)
        val a = keys[left]
        val b = keys[(left + 1).coerceAtMost(keys.lastIndex)]
        val f = ((t-a.tNanos).toDouble() / (b.tNanos-a.tNanos).coerceAtLeast(1)).coerceIn(0.0,1.0).toFloat()
        fun mix(x: Float, y: Float) = x + (y-x)*f
        val w = mix(a.w,b.w)
        val h = mix(a.h,b.h)
        return Matrix().apply {
            setTranslate(1-2*mix(a.cx,b.cx), 2*mix(a.cy,b.cy)-1)
            postScale(sourceAspect,1f)
            postRotate(mix(a.rollDeg,b.rollDeg))
            postScale(1f/(w*sourceAspect),1f/h)
        }
    }
}

/** A 4×5 row-major photo filter (offsets in 0–255) as the column-major 4×4 matrix the video shaders take. */
internal fun videoMatrix(look: FloatArray) = FloatArray(16).also { out ->
    for (row in 0 until 3) {
        for (col in 0 until 3) out[col*4+row] = look[row*5+col]
        out[12+row] = look[row*5+4]/255f
    }
    out[15] = 1f
}

data class VideoInfo(val width: Int, val height: Int, val durationMs: Long)

suspend fun videoInfo(context: Context, source: Uri): VideoInfo = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, source)
            fun field(key: Int) = requireNotNull(reader.extractMetadata(key)).toInt()
            val w = field(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = field(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotated = (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0) % 180 != 0
            VideoInfo(if (rotated) h else w, if (rotated) w else h, field(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong())
        } finally { reader.release() }
    }
/** A trim between two frames of a low-FPS take cannot produce a video sample for the muxer. */
private suspend fun hasVideoFrame(context: Context, source: Uri, startMs: Long, endMs: Long) =
    withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, source, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return@withContext false
            extractor.selectTrack(track)
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            while (extractor.sampleTime >= 0 && extractor.sampleTime < startMs * 1000) {
                if (!extractor.advance()) return@withContext false
            }
            extractor.sampleTime in (startMs * 1000) until (endMs * 1000)
        } finally { extractor.release() }
    }

suspend fun exportTake(context: Context, source: Uri, report: TakeReport, aspect: Aspect,
    solve: (Aspect, Int, Int) -> List<CropKey>): Uri =
    exportVersion(context, source, report, aspect, "Reframe", solve = solve)

suspend fun exportVersion(context: Context, source: Uri, report: TakeReport, aspect: Aspect,
    name: String, nativeAspect: Boolean = false, look: FloatArray? = null,
    solve: (Aspect, Int, Int) -> List<CropKey>): Uri {
    val (width,height,duration) = videoInfo(context, source)
    val landscape = aspect == Aspect.LANDSCAPE_16_9
    val outputWidth = if (nativeAspect) width / 2 * 2 else if (landscape) 1920 else 1080
    val outputHeight = if (nativeAspect) height / 2 * 2 else if (landscape) 1080 else 1920
    val ratio = outputWidth.toFloat()/outputHeight/(width.toFloat()/height)
    val keys = withContext(Dispatchers.Default) { solve(aspect,width,height) }.ifEmpty {
        listOf(CropKey(0,.5f,.5f,minOf(1f,ratio),minOf(1f,1f/ratio),0f))
    }
    val start = report.inMs.coerceIn(0,(duration-1).coerceAtLeast(0))
    val end = report.outMs.takeIf { it > start }?.coerceAtMost(duration) ?: duration
    if (start > 0 || end < duration) require(hasVideoFrame(context, source, start, end)) {
        "No video frame in that trim. Include more of the take."
    }
    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(end).build()
    val colour = look?.let(::videoMatrix)
    val effects = listOfNotNull(CropMotion(keys,start,width.toFloat()/height),
        Presentation.createForWidthAndHeight(outputWidth,outputHeight,Presentation.LAYOUT_STRETCH_TO_FIT),
        colour?.let { RgbMatrix { _, _ -> it } })
    val edited = EditedMediaItem.Builder(MediaItem.Builder().setUri(source).setClippingConfiguration(clip).build())
        .setEffects(Effects(emptyList(), effects)).build()
    val file = File.createTempFile("reframe-", ".mp4", context.cacheDir)
    try {
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { result ->
                // Filters are tuned on display values, as photos are, so the shaders must not work in linear light.
                val processor = DefaultVideoFrameProcessor.Factory.Builder()
                    .setSdrWorkingColorSpace(DefaultVideoFrameProcessor.WORKING_COLOR_SPACE_ORIGINAL).build()
                val transformer = Transformer.Builder(context).setVideoFrameProcessorFactory(processor).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (result.isActive) result.resume(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (result.isActive) result.resumeWithException(exportException)
                    }
                }).build()
                transformer.start(edited,file.absolutePath)
                result.invokeOnCancellation { android.os.Handler(context.mainLooper).post { transformer.cancel() } }
            }
        }
        return saveVideo(context, name) { out -> file.inputStream().use { it.copyTo(out) } }
    } finally { file.delete() }
}

/** Saves an untouched copy of [source] next to the exported versions. */
suspend fun copyVideo(context: Context, source: Uri, name: String): Uri = saveVideo(context, name) { out ->
    requireNotNull(context.contentResolver.openInputStream(source)).use { it.copyTo(out) }
}

private suspend fun saveVideo(context: Context, name: String, write: (OutputStream) -> Unit): Uri = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME,"$name-${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE,"video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/Solake/Exports")
        put(MediaStore.Video.Media.IS_PENDING,1)
    }
    val uri = requireNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values))
    try {
        requireNotNull(resolver.openOutputStream(uri)).use(write)
        values.clear()
        values.put(MediaStore.Video.Media.IS_PENDING,0)
        check(resolver.update(uri,values,null,null) == 1)
        uri
    } catch (e: Throwable) { resolver.delete(uri,null,null); throw e }
}
