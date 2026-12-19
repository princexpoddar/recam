package com.rehearsecam.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.rehearsecam.contracts.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class ReferenceFrame(val image: Bitmap, val pose: List<Lm>?, val atMs: Long,
    val angle: Float? = null, val subject: NormRect? = null)
data class ShotReference(val frames: List<ReferenceFrame>, val durationMs: Long)

/** Sample up to eight positions across a short reference passage. All pixels stay local. */
suspend fun readReference(context: Context, uri: Uri): ShotReference {
    val samples = mutableListOf<Pair<Long, Bitmap>>()
    var duration = 0L
    val resolver = context.contentResolver
    val mime = resolver.getType(uri) ?: android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(uri.lastPathSegment?.substringAfterLast('.')?.lowercase().orEmpty())
    if (mime?.startsWith("video/") == true) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context,uri)
            duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?.coerceIn(1,12_000) ?: error("Cannot read video duration")
            val count = minOf(8,((duration+499)/500).toInt())
            repeat(count) { i ->
                currentCoroutineContext().ensureActive()
                val ms = i*duration/count
                reader.getScaledFrameAtTime(ms*1000,MediaMetadataRetriever.OPTION_CLOSEST,384,384)?.let { samples.add(ms to it) }
            }
        } finally { reader.release() }
    } else {
        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)) { decoder,info,_ ->
            val scale = minOf(1f,512f/maxOf(info.size.width,info.size.height))
            decoder.setTargetSize(maxOf(1,(info.size.width*scale).toInt()),maxOf(1,(info.size.height*scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        samples.add(0L to image)
    }
    require(samples.isNotEmpty()) { "No readable frame in this reference" }
    val frames = newPoseDetector(context).use { detector ->
        samples.map { (time, image) ->
            currentCoroutineContext().ensureActive()
            val rgb = softwareImage(image)
            // MPImage owns its input. Keep the displayed reference alive after inference.
            ReferenceFrame(rgb, detectPose(detector, rgb.copy(Bitmap.Config.ARGB_8888, false)), time, strongLineAngle(rgb))
        }
    }
    return ShotReference(frames,duration)
}

fun ShotReference.trackRegion(region: NormRect): ShotReference {
    val tracker = ProductTracker()
    return copy(frames = frames.map { it.copy(subject = tracker.update(it.image, region)) })
}

/** Estimate the roll of strong horizontal/vertical lines. Ambiguous patterns carry no angle cue. */
fun strongLineAngle(image: Bitmap): Float? {
    val scale = minOf(1f, 96f / maxOf(image.width, image.height))
    val small = Bitmap.createScaledBitmap(image, maxOf(1, (scale*image.width).toInt()), maxOf(1, (scale*image.height).toInt()), true)
    val w = small.width
    val h = small.height
    val pixels = IntArray(w*h)
    try { small.getPixels(pixels, 0, w, 0, 0, w, h) } finally { if (small !== image) small.recycle() }
    fun luminance(pixel: Int) = (77*(pixel shr 16 and 255) + 150*(pixel shr 8 and 255) + 29*(pixel and 255)) shr 8
    val bins = IntArray(31)
    var total = 0
    for (y in 1 until h-1) for (x in 1 until w-1) {
        val i = y*w+x
        val dx = luminance(pixels[i+1]) - luminance(pixels[i-1])
        val dy = luminance(pixels[i+w]) - luminance(pixels[i-w])
        val weight = kotlin.math.abs(dx) + kotlin.math.abs(dy)
        if (weight < 50) continue
        val angle = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble()))
        val folded = ((angle + 225) % 90) - 45
        bins[((folded + 45)/3).toInt().coerceIn(bins.indices)] += weight
        total += weight
    }
    if (total < 1800) return null
    val peak = bins.indices.maxByOrNull { bins[it] } ?: return null
    if ((maxOf(0,peak-1)..minOf(bins.lastIndex,peak+1)).sumOf { bins[it] } < total*.55) return null
    return (peak*3 - 45).toFloat()
}

private fun newPoseDetector(context: Context): PoseLandmarker {
    val options = PoseLandmarker.PoseLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose.task").build()).build()
    return PoseLandmarker.createFromOptions(context, options)
}

private fun softwareImage(image: Bitmap): Bitmap =
    if (image.config == Bitmap.Config.ARGB_8888) image else image.copy(Bitmap.Config.ARGB_8888, false).also { image.recycle() }

private fun detectPose(detector: PoseLandmarker, image: Bitmap): List<Lm>? =
    BitmapImageBuilder(image).build().use { mp -> detector.detect(mp).landmarks().firstOrNull()?.map {
        Lm(it.x(), it.y(), it.z(), it.visibility().orElse(1f))
    } }

/** For devices that cannot run analysis while encoding. Decode pairs across the take, bounded to 180 frames. */
suspend fun scanRecordedSubjects(context: Context, uri: Uri, region: NormRect?): List<FrameObs> = withContext(Dispatchers.Default) {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
        val step = maxOf(1_000L, (duration + 89) / 90)
        val tracker = ProductTracker()
        newPoseDetector(context).use { detector ->
            buildList {
                for (base in 0L until duration step step) for (time in listOf(base, base + 500L)) {
                    if (time >= duration) continue
                    currentCoroutineContext().ensureActive()
                    val image = reader.getScaledFrameAtTime(time * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 384, 384)
                        ?.let(::softwareImage) ?: continue
                    try {
                        val objectBox = tracker.update(image, region)
                        add(FrameObs(time * 1_000_000, 1f, false, detectPose(detector, image), null, emptyList(), null,
                            LumaStats(.5f, null, .5f, null, null, 0f, 0f), ChromaStats(null, null), 0f,
                            ImuObs(0f, 0f, 0f, false), null, objectBox = objectBox))
                    } finally { image.recycle() }
                }
            }
        }
    } finally { reader.release() }
}

suspend fun saveVideoCover(context: Context, uri: Uri, atMs: Long, look: PhotoLook? = null): Uri = withContext(Dispatchers.IO) {
    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        val image = requireNotNull(reader.getScaledFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 1920, 1920)) {
            "Could not read the cover frame"
        }
        val styled = if (look == null) image else withLook(image, look).also { image.recycle() }
        try { saveJpeg(context, styled, "Solake-cover-${System.currentTimeMillis()}.jpg") }
        finally { styled.recycle() }
    } finally { reader.release() }
}
