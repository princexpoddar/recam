package com.rehearsecam.perception

import kotlin.math.abs

/** A colour look as a 4×5 row-major colour matrix (the layout Android and Compose ColorMatrix use). */
class PhotoLook(val name: String, val matrix: FloatArray)

object PhotoLooks {
    private val identity = floatArrayOf(1f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f)
    private fun scale(r: Float, g: Float, b: Float, offset: Float = 0f) =
        floatArrayOf(r,0f,0f,0f,offset, 0f,g,0f,0f,offset, 0f,0f,b,0f,offset, 0f,0f,0f,1f,0f)
    private fun contrast(c: Float) = (128f*(1f-c)).let { o -> scale(c,c,c,o) }
    private fun saturation(s: Float): FloatArray {
        val (r, g, b) = Triple(.2126f*(1-s), .7152f*(1-s), .0722f*(1-s))
        return floatArrayOf(r+s,g,b,0f,0f, r,g+s,b,0f,0f, r,g,b+s,0f,0f, 0f,0f,0f,1f,0f)
    }
    /** Applies [first] then [second]. */
    internal fun then(first: FloatArray, second: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 5) {
                var sum = if (col == 4) second[row*5+4] else 0f
                for (k in 0 until 4) sum += second[row*5+k] * first[k*5+col]
                out[row*5+col] = sum
            }
        }
        return out
    }

    val ORIGINAL = PhotoLook("Original", identity)
    val WARM = PhotoLook("Warm", scale(1.08f, 1.02f, .88f, 4f))
    val COOL = PhotoLook("Cool", scale(.92f, 1f, 1.1f, 2f))
    val VIVID = PhotoLook("Vivid", then(saturation(1.35f), contrast(1.08f)))
    val BRIGHT = PhotoLook("Bright", then(scale(1.2f, 1.2f, 1.2f, 10f), contrast(.95f)))
    val MONO = PhotoLook("Mono", then(saturation(0f), contrast(1.12f)))
    val MATTE = PhotoLook("Matte", then(saturation(.85f), scale(.85f, .85f, .85f, 24f)))
    val all = listOf(ORIGINAL, WARM, COOL, VIVID, BRIGHT, MONO, MATTE)
}

/**
 * What a saved photo looks like: overall light and colour, and the background around the person.
 * Background fields are null when the segmenter found no one.
 */
data class SceneStats(
    val luma: Float,
    val saturation: Float,
    /** Mean (red − blue) / 255: below zero is a blue cast, above zero a yellow-orange one. */
    val warmth: Float,
    val personFraction: Float,
    /** Share of background pixels on a strong edge: high means a busy, cluttered background. */
    val backgroundClutter: Float?,
    /** Background brightness minus the person's brightness, 0–1 scale. */
    val backgroundGlare: Float?,
)

data class PhotoAdvice(val look: PhotoLook, val lookReason: String, val background: String?, val suggestBlur: Boolean)

object PhotoAdvisor {
    const val MIN_PERSON = .03f
    const val BUSY = .16f
    const val GLARE = .22f

    /** [pixels] is ARGB, [mask] is the person confidence mask (any size) or null. */
    fun stats(pixels: IntArray, w: Int, h: Int, mask: FloatArray?, mw: Int, mh: Int): SceneStats {
        fun luma(p: Int) = (77*((p shr 16) and 255) + 150*((p shr 8) and 255) + 29*(p and 255)) shr 8
        fun person(x: Int, y: Int): Float {
            if (mask == null || mw <= 0 || mh <= 0) return 0f
            return mask[(y*mh/h).coerceIn(0,mh-1)*mw + (x*mw/w).coerceIn(0,mw-1)]
        }
        var n = 0; var lumaSum = 0L; var satSum = 0f; var warmSum = 0L
        var personN = 0; var personLuma = 0L
        var bgN = 0; var bgLuma = 0L; var bgEdges = 0
        for (y in 1 until h-1 step 2) for (x in 1 until w-1 step 2) {
            val p = pixels[y*w+x]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            val l = luma(p)
            val max = maxOf(r,g,b); val min = minOf(r,g,b)
            n++; lumaSum += l; warmSum += r-b
            satSum += if (max == 0) 0f else (max-min).toFloat()/max
            val conf = person(x,y)
            if (conf > .5f) { personN++; personLuma += l }
            else if (conf < .2f) {
                bgN++; bgLuma += l
                val gradient = abs(luma(pixels[y*w+x+1])-luma(pixels[y*w+x-1])) + abs(luma(pixels[(y+1)*w+x])-luma(pixels[(y-1)*w+x]))
                if (gradient > 48) bgEdges++
            }
        }
        val count = n.coerceAtLeast(1)
        val personFraction = personN.toFloat()/count
        val found = mask != null && personFraction >= MIN_PERSON && bgN > count/10
        return SceneStats(
            luma = lumaSum/(255f*count),
            saturation = satSum/count,
            warmth = warmSum/(255f*count),
            personFraction = personFraction,
            backgroundClutter = if (found) bgEdges.toFloat()/bgN else null,
            backgroundGlare = if (found) (bgLuma.toFloat()/bgN - personLuma.toFloat()/personN)/255f else null,
        )
    }

    fun advise(s: SceneStats): PhotoAdvice {
        val (look, reason) = when {
            s.luma < .32f -> PhotoLooks.BRIGHT to "The photo is a little dark. Bright lifts it."
            s.warmth < -.04f -> PhotoLooks.WARM to "The light is bluish. Warm brings back natural skin tones."
            s.warmth > .16f -> PhotoLooks.COOL to "The light is very yellow. Cool balances it."
            s.saturation < .18f -> PhotoLooks.VIVID to "Colours look flat. Vivid makes them pop."
            s.luma > .72f -> PhotoLooks.MATTE to "The photo is very bright. Matte softens it."
            else -> PhotoLooks.VIVID to "Light and colour look balanced. Vivid adds a little punch."
        }
        val busy = (s.backgroundClutter ?: 0f) >= BUSY
        val glare = (s.backgroundGlare ?: 0f) >= GLARE
        val background = when {
            busy && glare -> "The background is busy and brighter than you. Stand in front of a plain wall with the light on your face, or blur the background."
            busy -> "The background is busy and pulls attention from you. Try a plain wall, tidy what is behind you, or blur the background."
            glare -> "The background is brighter than you, so you look dark. Turn so the window or light is beside or in front of you."
            else -> null
        }
        return PhotoAdvice(look, reason, background, busy)
    }
}

/** Where the person sits in a photo, in normalised coordinates: centre and the top of their head. */
data class SubjectSpot(val cx: Float, val cy: Float, val top: Float)

/** Cuts a vertical and a horizontal photo out of one full-frame shot. */
object Reframe {
    const val VERTICAL = 9f / 16f
    const val HORIZONTAL = 16f / 9f

    /** The person's centre and head from a segmentation mask, or null when no person fills enough of it. */
    fun subject(mask: FloatArray, mw: Int, mh: Int): SubjectSpot? {
        var n = 0; var sx = 0.0; var sy = 0.0; var top = mh
        for (y in 0 until mh) for (x in 0 until mw) if (mask[y*mw + x] > .5f) {
            n++; sx += x; sy += y; if (y < top) top = y
        }
        if (n < mw*mh*PhotoAdvisor.MIN_PERSON) return null
        return SubjectSpot(((sx/n + .5)/mw).toFloat(), ((sy/n + .5)/mh).toFloat(), top.toFloat()/mh)
    }

    /**
     * Left, top, width and height of the largest [aspect] (width / height) crop of a [w]×[h] image, centred on
     * [spot] and moved down no further than keeps a little room above the head. Centred on the frame without a spot.
     */
    fun crop(w: Int, h: Int, aspect: Float, spot: SubjectSpot?): IntArray {
        val cw: Int; val ch: Int
        if (w.toFloat() / h > aspect) { ch = h; cw = (h * aspect).toInt().coerceAtMost(w) }
        else { cw = w; ch = (w / aspect).toInt().coerceAtMost(h) }
        val cx = (spot?.cx ?: .5f) * w
        val cy = (spot?.cy ?: .5f) * h
        var left = (cx - cw / 2f).toInt()
        var top = (cy - ch / 2f).toInt()
        spot?.let { top = minOf(top, ((it.top - .06f) * h).toInt()) }
        left = left.coerceIn(0, w - cw)
        top = top.coerceIn(0, h - ch)
        return intArrayOf(left, top, cw, ch)
    }
}
