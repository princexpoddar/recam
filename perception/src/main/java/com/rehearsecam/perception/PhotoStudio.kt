package com.rehearsecam.perception

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter

/** A small upright copy of a saved photo, its person mask, a background-blurred copy, the advice and a suggested touch-up. */
class PhotoAnalysis(
    val preview: Bitmap,
    val blurredPreview: Bitmap?,
    val mask: FloatArray?,
    val maskWidth: Int,
    val maskHeight: Int,
    val stats: SceneStats,
    val advice: PhotoAdvice,
    val touchUp: PhotoEdit,
)

private fun decode(context: Context, uri: Uri, longest: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = true
        val scale = minOf(1f, longest.toFloat() / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize((info.size.width*scale).toInt().coerceAtLeast(1), (info.size.height*scale).toInt().coerceAtLeast(1))
    }

/** The selfie segmenter's person mask for [image], or nulls when it finds nothing or fails. */
private fun personMask(context: Context, image: Bitmap): Triple<FloatArray?, Int, Int> = runCatching {
    val options = ImageSegmenter.ImageSegmenterOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie.task").build())
        .setOutputConfidenceMasks(true).build()
    ImageSegmenter.createFromOptions(context, options).use { segmenter ->
        // Closing an MPImage recycles its bitmap, so the segmenter gets its own copy.
        BitmapImageBuilder(image.copy(Bitmap.Config.ARGB_8888, false)).build().use { mp ->
            val masks = segmenter.segment(mp).confidenceMasks().orElse(emptyList())
            try {
                masks.lastOrNull()?.let { m ->
                    val values = ByteBufferExtractor.extract(m).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
                    Triple<FloatArray?, Int, Int>(FloatArray(m.width*m.height).also { values.get(it) }, m.width, m.height)
                } ?: Triple(null, 0, 0)
            } finally { masks.forEach { it.close() } }
        }
    }
}.getOrDefault(Triple(null, 0, 0))

/** Runs on a background thread. */
fun analyzePhoto(context: Context, uri: Uri, person: Boolean = true): PhotoAnalysis {
    val preview = decode(context, uri, 512)
    val (mask, mw, mh) = if (person) personMask(context, preview) else Triple(null, 0, 0)
    val pixels = IntArray(preview.width*preview.height)
    preview.getPixels(pixels, 0, preview.width, 0, 0, preview.width, preview.height)
    val stats = PhotoAdvisor.stats(pixels, preview.width, preview.height, mask, mw, mh)
    val advice = PhotoAdvisor.advise(stats)
    val blurred = if (stats.backgroundClutter != null) mask?.let { blurBackground(preview, it, mw, mh) } else null
    val subject = if (stats.backgroundClutter != null) mask else null
    val touchUp = PhotoEditor.suggest(pixels, preview.width, preview.height, subject, mw, mh, keepColour = !person)
    return PhotoAnalysis(preview, blurred, subject, mw, mh, stats, advice, touchUp)
}

private fun softBlur(source: Bitmap): Bitmap {
    val small = Bitmap.createScaledBitmap(source, (source.width/16).coerceAtLeast(1), (source.height/16).coerceAtLeast(1), true)
    val middle = Bitmap.createScaledBitmap(small, (source.width/4).coerceAtLeast(1), (source.height/4).coerceAtLeast(1), true)
    small.recycle()
    return Bitmap.createScaledBitmap(middle, source.width, source.height, true).also { middle.recycle() }
}

/** Keeps the person sharp and blurs everything the segmenter marks as background, blending along the mask edge. */
fun blurBackground(source: Bitmap, mask: FloatArray, mw: Int, mh: Int): Bitmap {
    val w = source.width
    val h = source.height
    val blurred = softBlur(source)
    val sharp = IntArray(w*h).also { source.getPixels(it, 0, w, 0, 0, w, h) }
    val soft = IntArray(w*h).also { blurred.getPixels(it, 0, w, 0, 0, w, h) }
    blurred.recycle()
    fun maskAt(x: Int, y: Int): Float {
        val fx = (x + .5f) * mw / w - .5f
        val fy = (y + .5f) * mh / h - .5f
        val x0 = fx.toInt().coerceIn(0, mw-1); val y0 = fy.toInt().coerceIn(0, mh-1)
        val x1 = (x0+1).coerceAtMost(mw-1); val y1 = (y0+1).coerceAtMost(mh-1)
        val ax = (fx-x0).coerceIn(0f,1f); val ay = (fy-y0).coerceIn(0f,1f)
        val top = mask[y0*mw+x0]*(1-ax) + mask[y0*mw+x1]*ax
        val bottom = mask[y1*mw+x0]*(1-ax) + mask[y1*mw+x1]*ax
        return top*(1-ay) + bottom*ay
    }
    for (y in 0 until h) for (x in 0 until w) {
        val i = y*w+x
        val a = ((maskAt(x,y) - .3f) / .4f).coerceIn(0f,1f)
        if (a >= 1f) continue
        val p = sharp[i]; val q = soft[i]
        fun mix(shift: Int) = (((p shr shift) and 255)*a + ((q shr shift) and 255)*(1-a)).toInt()
        sharp[i] = (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
    return Bitmap.createBitmap(sharp, w, h, Bitmap.Config.ARGB_8888)
}

/** [source] with [look] applied, as a new bitmap. */
internal fun withLook(source: Bitmap, look: PhotoLook): Bitmap {
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(look.matrix))
    })
    return out
}

/** [source] with the slider adjustments and the look applied, as a new bitmap. Runs on a background thread. */
fun renderEdit(source: Bitmap, edit: PhotoEdit, look: PhotoLook): Bitmap {
    if (edit.isNeutral) return withLook(source, look)
    val pixels = IntArray(source.width*source.height)
    source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
    return Bitmap.createBitmap(PhotoEditor.render(pixels, source.width, source.height, edit, look),
        source.width, source.height, Bitmap.Config.ARGB_8888)
}

/** The 9:16 and 16:9 cuts of [image], vertical first, framed on the person in [analysis]. */
fun orientationCuts(image: Bitmap, analysis: PhotoAnalysis?): List<Bitmap> {
    val spot = analysis?.mask?.let { Reframe.subject(it, analysis.maskWidth, analysis.maskHeight) }
    return listOf(Reframe.VERTICAL, Reframe.HORIZONTAL).map { aspect ->
        val (left, top, w, h) = Reframe.crop(image.width, image.height, aspect, spot).toList()
        val cut = Bitmap.createBitmap(image, left, top, w, h)
        if (cut === image) image.copy(Bitmap.Config.ARGB_8888, false) else cut
    }
}

/**
 * Renders [edit] and [look] (and optionally the background blur) on a full-size copy and saves it to Pictures/Solake.
 * With [bothOrientations] the edited vertical and horizontal cuts are saved as well.
 */
fun saveEditedPhoto(context: Context, uri: Uri, look: PhotoLook, blur: Boolean, analysis: PhotoAnalysis? = null,
    edit: PhotoEdit = PhotoEdit(), bothOrientations: Boolean = false): Uri {
    val full = decode(context, uri, 2400)
    val base = if (blur && analysis?.mask != null) blurBackground(full, analysis.mask, analysis.maskWidth, analysis.maskHeight)
        .also { full.recycle() } else full
    val out = renderEdit(base, edit, look)
    base.recycle()
    val style = if (edit.isNeutral) look.name.lowercase() else if (look === PhotoLooks.ORIGINAL) "edited" else "edited-${look.name.lowercase()}"
    val stamp = System.currentTimeMillis()
    try {
        if (bothOrientations) orientationCuts(out, analysis).zip(listOf("vertical", "horizontal")).forEach { (cut, name) ->
            try { saveJpeg(context, cut, "Solake-$name-$style-$stamp.jpg") } finally { cut.recycle() }
        }
        return saveJpeg(context, out, "Solake-$style${if (blur) "-blur" else ""}-$stamp.jpg")
    } finally { out.recycle() }
}

internal fun saveJpeg(context: Context, image: Bitmap, name: String): Uri {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Solake")
    }
    val resolver = context.contentResolver
    val target = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "Could not save the photo" }
    try {
        checkNotNull(resolver.openOutputStream(target)) { "Could not save the photo" }.use {
            check(image.compress(Bitmap.CompressFormat.JPEG, 92, it)) { "Could not save the photo" }
        }
        resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) { resolver.delete(target, null, null); throw e }
    return target
}

/**
 * Saves a 9:16 vertical and a 16:9 horizontal photo cut from one full-frame shot, both framed on the person
 * when [person] is true and coloured with [look]. Returns the vertical, then the horizontal. Runs on a background thread.
 */
fun saveBothOrientations(context: Context, uri: Uri, person: Boolean = true, look: PhotoLook? = null): List<Uri> {
    val original = decode(context, uri, 4032)
    val full = if (look == null) original else withLook(original, look).also { original.recycle() }
    try {
        val spot = if (!person) null else {
            val small = Bitmap.createScaledBitmap(full, 512 * full.width / maxOf(full.width, full.height),
                512 * full.height / maxOf(full.width, full.height), true)
            val (mask, mw, mh) = personMask(context, small)
            if (small !== full) small.recycle()
            mask?.let { Reframe.subject(it, mw, mh) }
        }
        val stamp = System.currentTimeMillis()
        return listOf(Reframe.VERTICAL to "vertical", Reframe.HORIZONTAL to "horizontal").map { (aspect, name) ->
            val (left, top, w, h) = Reframe.crop(full.width, full.height, aspect, spot).toList()
            val cut = Bitmap.createBitmap(full, left, top, w, h)
            try { saveJpeg(context, cut, "Solake-$name-$stamp.jpg") } finally { if (cut !== full) cut.recycle() }
        }
    } finally { full.recycle() }
}
