package com.rehearsecam.compose

import com.rehearsecam.contracts.BurstFrame
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.RankedPhoto
import com.rehearsecam.framing.ProfileSpec
import kotlin.math.abs

/** The five quality terms of Eq. 12, each in [0, 1]. */
data class PhotoQuality(val complete: Float, val eyes: Float, val sharp: Float, val comp: Float, val exposure: Float) {
    val q: Float get() = 0.30f * complete + 0.20f * eyes + 0.20f * sharp + 0.15f * comp + 0.15f * exposure
}

/**
 * Burst ranking (report §5.7, Eq. 12): Q = 0.30 φcomplete + 0.20 φeyes + 0.20 φsharp + 0.15 φcomp + 0.15 φexposure.
 * Returns the top three, each with a one-line reason in the session language.
 */
class BurstRanker(
    private val spec: ProfileSpec,
    private val scorer: CompositionScorer,
    private val lang: Lang = Lang.EN,
) {
    fun quality(obs: FrameObs, maxSharpness: Float): PhotoQuality {
        val pose = obs.pose
        val req = spec.required
        val complete = if (pose == null) 0f else if (req.isEmpty()) 1f else
            req.count { i -> pose[i].let { it.visibility >= 0.5f && it.x in 0f..1f && it.y in 0f..1f } } / req.size.toFloat()
        val face = obs.face
        val eyes = when {
            spec.customShot && spec.required.none { it in 0..10 } -> 1f
            face == null -> 0f
            face.leftEyeOpen == null || face.rightEyeOpen == null -> 0.5f
            else -> minOf(face.leftEyeOpen!!, face.rightEyeOpen!!).coerceIn(0f, 1f)
        }
        val sharp = if (maxSharpness <= 0f) 0f else (obs.sharpness / maxSharpness).coerceIn(0f, 1f)
        val y = obs.luma.face ?: obs.luma.global
        val exposure = (1f - abs(y - 0.5f) / 0.5f - 2f * obs.luma.clippedHigh).coerceIn(0f, 1f)
        return PhotoQuality(complete, eyes, sharp, scorer.score(obs), exposure)
    }

    fun rank(frames: List<BurstFrame>, top: Int = 3): List<RankedPhoto> {
        if (frames.isEmpty()) return emptyList()
        if (spec.tracksObject) return rankProducts(frames, top)
        val maxSharp = frames.maxOf { it.obs.sharpness }
        val scored = frames.map { it to quality(it.obs, maxSharp) }
        // A term earns a superlative ("sharpest") only when one frame is strictly best at it.
        val uniqueBest = Term.entries.associateWith { t ->
            val sorted = scored.sortedByDescending { it.second.of(t) }
            if (sorted.size == 1 || sorted[0].second.of(t) > sorted[1].second.of(t) + 1e-6f) sorted[0].first.index else null
        }
        return scored.sortedWith(compareByDescending<Pair<BurstFrame, PhotoQuality>> { it.second.q }.thenBy { it.first.index })
            .take(top)
            .map { (f, q) -> RankedPhoto(f.index, q.q, reason(q) { t -> uniqueBest[t] == f.index }) }
    }

    private fun rankProducts(frames: List<BurstFrame>, top: Int): List<RankedPhoto> {
        val sharpest = frames.maxOf { it.obs.sharpness }.coerceAtLeast(1f)
        return frames.map { frame ->
            val obs = frame.obs
            val detail = (obs.sharpness / sharpest).coerceIn(0f, 1f)
            val level = obs.objectLuma ?: obs.luma.global
            val light = (1f - 2 * abs(level - .5f) - obs.luma.clippedHigh).coerceIn(0f, 1f)
            val score = .65f * detail + .35f * light
            val reason = if (lang == Lang.HI) "वस्तु की स्पष्टता और रोशनी" else
                if (detail >= .9f) "Clear product detail" else "Product detail and exposure"
            RankedPhoto(frame.index, score, reason)
        }.sortedByDescending { it.score }.take(top)
    }

    /** [good]: at least this to be named a strength; [bad]: below this it is the weakness. */
    private enum class Term(val weight: Float, val good: Float, val bad: Float) {
        COMPLETE(0.30f, 0.999f, 0.999f), EYES(0.20f, 0.85f, 0.6f), SHARP(0.20f, 0.85f, 0.6f),
        COMP(0.15f, 0.85f, 0.6f), EXPOSURE(0.15f, 0.85f, 0.6f),
    }

    private fun PhotoQuality.of(t: Term) = when (t) {
        Term.COMPLETE -> complete; Term.EYES -> eyes; Term.SHARP -> sharp; Term.COMP -> comp; Term.EXPOSURE -> exposure
    }

    /** Up to two strengths (by weighted value), then the largest weighted weakness, if any. */
    private fun reason(q: PhotoQuality, isUniqueBest: (Term) -> Boolean): String {
        val strengths = Term.entries.filter { q.of(it) >= it.good && (it != Term.EYES || !spec.customShot || spec.required.any { index -> index in 0..10 }) }.sortedByDescending { it.weight * q.of(it) }.take(2)
        val weakness = Term.entries.filter { q.of(it) < it.bad }.maxByOrNull { it.weight * (1f - q.of(it)) }
        val good = strengths.map { t -> good(t, superlative = isUniqueBest(t)) }
        val text = when {
            good.isEmpty() && weakness == null -> if (lang == Lang.EN) "A balanced shot" else "संतुलित फ़ोटो"
            good.isEmpty() -> if (lang == Lang.EN) "Best of the rest, but ${bad(weakness!!)}" else "बाकी में सबसे अच्छी, पर ${bad(weakness!!)}"
            weakness == null -> good.joinToString(", ")
            else -> good.joinToString(", ") + (if (lang == Lang.EN) "; " else "; ") + bad(weakness)
        }
        val end = if (lang == Lang.EN) "." else "।"
        return text.replaceFirstChar { it.uppercase() } + end
    }

    private fun good(t: Term, superlative: Boolean): String = when (lang) {
        Lang.EN -> when (t) {
            Term.COMPLETE -> if (spec.customShot && spec.required.size < 33) "requested framing" else "whole body in frame"
            Term.EYES -> "eyes open"
            Term.SHARP -> if (superlative) "sharpest of the burst" else "sharp"
            Term.COMP -> if (superlative) "best composed" else "well composed"
            Term.EXPOSURE -> "well exposed"
        }
        Lang.HI -> when (t) {
            Term.COMPLETE -> if (spec.customShot && spec.required.size < 33) "चुना हुआ हिस्सा फ़्रेम में" else "पूरा शरीर फ़्रेम में"
            Term.EYES -> "आँखें खुली"
            Term.SHARP -> if (superlative) "सबसे साफ़" else "साफ़"
            Term.COMP -> if (superlative) "सबसे अच्छी फ़्रेमिंग" else "अच्छी फ़्रेमिंग"
            Term.EXPOSURE -> "रोशनी सही"
        }
    }

    private fun bad(t: Term): String = when (lang) {
        Lang.EN -> when (t) {
            Term.COMPLETE -> "part of you is cut off"
            Term.EYES -> "eyes half closed"
            Term.SHARP -> "slightly blurred"
            Term.COMP -> "the framing could be better"
            Term.EXPOSURE -> "the exposure is off"
        }
        Lang.HI -> when (t) {
            Term.COMPLETE -> "शरीर का कुछ हिस्सा कटा है"
            Term.EYES -> "आँखें आधी बंद"
            Term.SHARP -> "थोड़ी धुंधली"
            Term.COMP -> "फ़्रेमिंग बेहतर हो सकती है"
            Term.EXPOSURE -> "रोशनी ठीक नहीं"
        }
    }
}
