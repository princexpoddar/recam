package com.rehearsecam.perception

import android.graphics.Bitmap
import com.rehearsecam.contracts.NormRect
import kotlin.math.abs

/** Tracks the patch the creator selected in the upright, unmirrored preview. */
internal class ProductTracker {
    private var selection: NormRect? = null
    private var previous: NormRect? = null
    private var reference: FloatArray? = null

    private val pixels = IntArray(96 * 96)

    fun update(image: Bitmap, region: NormRect?): NormRect? {
        if (region != null) {
            val thumb = Bitmap.createScaledBitmap(image,96,96,true)
            try { thumb.getPixels(pixels,0,96,0,0,96,96) } finally { if (thumb !== image) thumb.recycle() }
        }
        return update(pixels,96,96,region)
    }

    fun update(pixels: IntArray, imageWidth: Int, imageHeight: Int, region: NormRect?): NormRect? {
        if (region != selection || region == null) {
            selection = region
            previous = region
            reference = null
        }
        val anchor = previous ?: return null
        val pattern = reference ?: return anchor.also { reference = sample(pixels,imageWidth,imageHeight,anchor) }
        val w = anchor.x1 - anchor.x0
        val h = anchor.y1 - anchor.y0
        var best = anchor
        var lowest = Float.MAX_VALUE
        for (scale in SCALES) for (dx in OFFSETS) for (dy in OFFSETS) {
            val width = (w * scale).coerceIn(.02f, 1f)
            val height = (h * scale).coerceIn(.02f, 1f)
            val left = (anchor.x0 + (w-width)/2 + dx*w).coerceIn(0f, 1f-width)
            val top = (anchor.y0 + (h-height)/2 + dy*h).coerceIn(0f, 1f-height)
            val box = NormRect(left, top, left+width, top+height)
            val candidate = sample(pixels,imageWidth,imageHeight,box)
            var error = 0f
            for (i in candidate.indices) error += abs(candidate[i]-pattern[i])
            val score = error / candidate.size + abs(dx) + abs(dy) + abs(1-scale)
            if (score < lowest) { lowest = score; best = box }
        }
        return best.takeIf { lowest < 29f }?.also { previous = it }
    }

    companion object {
        private val SCALES = floatArrayOf(1f, .94f, 1.06f)
        private val OFFSETS = listOf(0f, -.08f, .08f, -.18f, .18f)
        private fun sample(pixels: IntArray, width: Int, height: Int, box: NormRect): FloatArray {
            return FloatArray(64) { i ->
                val x = box.x0 + (box.x1-box.x0) * ((i%8 + .5f)/8)
                val y = box.y0 + (box.y1-box.y0) * ((i/8 + .5f)/8)
                val pixel = pixels[(y*height).toInt().coerceIn(0,height-1)*width + (x*width).toInt().coerceIn(0,width-1)]
                ((77*((pixel shr 16) and 255) + 150*((pixel shr 8) and 255) + 29*(pixel and 255)) shr 8).toFloat()
            }
        }
    }
}
