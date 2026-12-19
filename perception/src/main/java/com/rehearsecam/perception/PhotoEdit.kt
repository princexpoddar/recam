package com.rehearsecam.perception

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One slider in the photo editor. [min] is -1 for adjustments that go both ways and 0 for those that only add. */
enum class Adjustment(val label: String, val min: Float = -1f) {
    BRIGHTNESS("Brightness"), CONTRAST("Contrast"), HIGHLIGHTS("Highlights"), SHADOWS("Shadows"),
    WHITES("White point", 0f), BLACKS("Black point", 0f), WARMTH("Warmth"), TINT("Tint"),
    SATURATION("Saturation"), SHARPNESS("Sharpness", 0f)
}

/** Slider positions, each from -1 to 1. Adjustments that are missing are at zero. */
data class PhotoEdit(val values: Map<Adjustment, Float> = emptyMap()) {
    operator fun get(item: Adjustment) = values[item] ?: 0f
    fun with(item: Adjustment, value: Float): PhotoEdit {
        val next = value.coerceIn(item.min, 1f)
        return PhotoEdit(if (abs(next) < .005f) values - item else values + (item to next))
    }
    val isNeutral get() = values.isEmpty()
}

object PhotoEditor {
    private fun luma(p: Int) = (77*((p shr 16) and 255) + 150*((p shr 8) and 255) + 29*(p and 255)) shr 8

    /** Output level for each input level of one channel with white-balance [gain]. Always rises with the input. */
    internal fun curve(edit: PhotoEdit, gain: Float): FloatArray {
        val black = edit[Adjustment.BLACKS]*.15f
        val white = 1f - edit[Adjustment.WHITES]*.25f
        val gamma = 2f.pow(-edit[Adjustment.BRIGHTNESS])
        val shadows = edit[Adjustment.SHADOWS]*.95f
        val highlights = edit[Adjustment.HIGHLIGHTS]*.95f
        val contrast = edit[Adjustment.CONTRAST]
        return FloatArray(256) { level ->
            var x = ((level/255f*gain - black)/(white-black)).coerceIn(0f, 1f).pow(gamma)
            x += shadows*x*(1-x)*(1-x) + highlights*x*x*(1-x)
            x += if (contrast > 0) contrast*(x*x*(3-2*x) - x) else contrast*.5f*(x-.5f)
            x.coerceIn(0f, 1f)*255f
        }
    }

    /** Applies [edit], then [look], to ARGB [pixels]. Safe to call from any thread. */
    fun render(pixels: IntArray, w: Int, h: Int, edit: PhotoEdit, look: PhotoLook = PhotoLooks.ORIGINAL): IntArray {
        val warmth = edit[Adjustment.WARMTH]*.2f
        val red = curve(edit, 1+warmth)
        val green = curve(edit, 1-edit[Adjustment.TINT]*.12f)
        val blue = curve(edit, 1-warmth)
        val saturation = 1 + edit[Adjustment.SATURATION]
        val sharpness = edit[Adjustment.SHARPNESS]*1.5f
        // The same visual radius on the small preview and the full-size copy.
        val reach = (maxOf(w, h)/1000f).roundToInt().coerceAtLeast(1)
        val m = look.matrix
        val out = IntArray(pixels.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y*w+x
            val p = pixels[i]
            var r = red[(p shr 16) and 255]
            var g = green[(p shr 8) and 255]
            var b = blue[p and 255]
            if (sharpness > 0f) {
                val left = maxOf(0, x-reach); val right = minOf(w-1, x+reach)
                val up = maxOf(0, y-reach)*w; val down = minOf(h-1, y+reach)*w
                val around = (luma(pixels[y*w+left]) + luma(pixels[y*w+right]) + luma(pixels[up+x]) + luma(pixels[down+x]))/4f
                val detail = ((luma(p)-around)*sharpness).coerceIn(-40f, 40f)
                r += detail; g += detail; b += detail
            }
            val grey = .2126f*r + .7152f*g + .0722f*b
            r = grey + (r-grey)*saturation
            g = grey + (g-grey)*saturation
            b = grey + (b-grey)*saturation
            fun channel(row: Int) = (m[row]*r + m[row+1]*g + m[row+2]*b + m[row+4] + .5f).toInt().coerceIn(0, 255)
            out[i] = (p and 0xFF000000.toInt()) or (channel(0) shl 16) or (channel(5) shl 8) or channel(10)
        }
        return out
    }

    /**
     * The touch-up this photo needs, measured from its histogram, colour cast and the person's brightness ([mask]).
     * [keepColour] leaves hue and saturation alone, for product photos.
     */
    fun suggest(pixels: IntArray, w: Int, h: Int, mask: FloatArray?, mw: Int, mh: Int, keepColour: Boolean = false): PhotoEdit {
        if (pixels.isEmpty()) return PhotoEdit()
        val counts = IntArray(256)
        val personCounts = IntArray(256)
        var n = 0; var personN = 0; var saturation = 0f
        var neutral = 0; var nr = 0L; var ng = 0L; var nb = 0L
        val step = maxOf(1, sqrt(pixels.size/60_000f).toInt())
        for (y in 0 until h step step) for (x in 0 until w step step) {
            val p = pixels[y*w+x]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            val l = luma(p)
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val s = if (max == 0) 0f else (max-min).toFloat()/max
            n++; counts[l]++; saturation += s
            if (s < .25f && l in 50..235) { neutral++; nr += r; ng += g; nb += b }
            if (mask != null && mw > 0 && mh > 0 && mask[(y*mh/h)*mw + x*mw/w] > .5f) { personN++; personCounts[l]++ }
        }
        fun level(histogram: IntArray, total: Int, share: Float): Float {
            var seen = 0
            for (i in 0..255) { seen += histogram[i]; if (seen >= total*share) return i/255f }
            return 1f
        }
        val low = level(counts, n, .01f)
        val high = level(counts, n, .99f)
        // A flat wall or a blank frame has no range to stretch; anything done to it would only add noise.
        if (high-low < .08f) return PhotoEdit()
        val blacks = (low*.6f/.15f).coerceIn(0f, .8f)
        val whites = ((.97f-high)/.25f).coerceIn(0f, .8f)
        val black = blacks*.15f; val white = 1-whites*.25f
        fun stretched(v: Float) = ((v-black)/(white-black)).coerceIn(.02f, .98f)
        // The person decides the exposure when there is one; a bright window behind them should not.
        val person = personN > n*PhotoAdvisor.MIN_PERSON
        val middle = stretched(if (person) level(personCounts, personN, .5f) else level(counts, n, .5f))
        // A person is only ever lifted: darkening someone because the wall behind them is pale looks wrong.
        val goal = if (middle < .42f) .42f else if (!person && middle > .68f) .68f else middle
        val brightness = (-ln(ln(goal)/ln(middle))/ln(2f)*.7f).coerceIn(-.4f, .6f)
        val dark = counts.take(38).sum().toFloat()/n
        val bright = counts.drop(236).sum().toFloat()/n
        val mean = counts.indices.sumOf { it.toDouble()*counts[it] }/n/255
        val spread = sqrt(counts.indices.sumOf { (it/255.0-mean).pow(2)*counts[it] }/n).toFloat()/(white-black)
        saturation /= n
        var edit = PhotoEdit()
            .with(Adjustment.BLACKS, blacks).with(Adjustment.WHITES, whites)
            .with(Adjustment.BRIGHTNESS, brightness)
            .with(Adjustment.SHADOWS, ((dark-.12f)*1.2f).coerceIn(0f, .5f))
            .with(Adjustment.HIGHLIGHTS, -((bright-.05f)*2f).coerceIn(0f, .6f))
            .with(Adjustment.CONTRAST, ((.22f-spread)*2.5f).coerceIn(0f, .35f))
            .with(Adjustment.SHARPNESS, .25f)
        if (!keepColour) {
            if (neutral > n/20) {
                val r = nr.toFloat()/neutral; val g = ng.toFloat()/neutral; val b = nb.toFloat()/neutral
                // Only part of the cast is removed, and less when few greys vouch for it, so a sunset stays a sunset.
                val trust = .5f*(neutral/(n*.4f)).coerceAtMost(1f)*if (saturation > .45f) .3f else 1f
                edit = edit.with(Adjustment.WARMTH, ((b-r)/(r+b)/.2f*trust).coerceIn(-.4f, .4f))
                    .with(Adjustment.TINT, ((2*g/(r+b)-1)/.12f*trust).coerceIn(-.3f, .3f))
            }
            edit = edit.with(Adjustment.SATURATION, if (saturation < .05f) 0f else ((.34f-saturation)*.9f).coerceIn(0f, .2f))
        }
        return edit
    }

    /** What a suggested touch-up does, in words: at most the three changes that show most. */
    fun describe(edit: PhotoEdit): String {
        val parts = listOf(
            edit[Adjustment.BRIGHTNESS] to if (edit[Adjustment.BRIGHTNESS] > 0) "brighter" else "a little darker",
            edit[Adjustment.SHADOWS] to "open shadows",
            edit[Adjustment.HIGHLIGHTS] to "softer highlights",
            maxOf(edit[Adjustment.CONTRAST], edit[Adjustment.WHITES]*.6f, edit[Adjustment.BLACKS]*.6f) to "more contrast",
            edit[Adjustment.WARMTH] to if (edit[Adjustment.WARMTH] > 0) "warmer light" else "less yellow",
            edit[Adjustment.SATURATION] to "richer colour",
        ).filter { abs(it.first) >= .06f }.sortedByDescending { abs(it.first) }.take(3).map { it.second }
        return when (parts.size) {
            0 -> "Light and colour already look good. Touch up only adds a little sharpness."
            1 -> "Suggested: ${parts[0]}."
            else -> "Suggested: ${parts.dropLast(1).joinToString(", ")} and ${parts.last()}."
        }
    }
}
