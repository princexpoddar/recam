package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Lang
import com.rehearsecam.core.StepKind
import com.rehearsecam.core.Units
import com.rehearsecam.framing.FindingCodes as C

/**
 * Deterministic guidance templates in English and Hindi (report §5.8, Appendix C). Directions and distances
 * come in the finding's params, already in the user's frame; templates never compute them.
 * Every code in [FindingCodes.ALL] renders in both languages; an unknown code gets a generic prompt.
 */
object Templates {
    fun render(f: Finding, lang: Lang): String = when (lang) {
        Lang.EN -> en(f)
        Lang.HI -> hi(f)
    }

    // ---------------------------------------------------------------- English

    private fun en(f: Finding): String {
        val p = f.params
        return when (f.code) {
            C.LIMB_OUT -> {
                val part = enPart(p["part"])
                when (val side = p["side"]) {
                    "left", "right" -> "Bring your $part in a little. It's slipping out on your $side."
                    "top" -> "Your $part is slipping out at the top."
                    "bottom" -> "Your $part is slipping out at the bottom."
                    else -> "I've lost your $part. Bring it back into view."
                }
            }
            C.SUBJECT_LOST -> if (f.params["subject"] == "product") "Tap the product so I can follow it again." else "I've lost you. Come back into the frame."
            C.PHONE_MOVED -> "Looks like the phone shifted. Could you set it back?"
            C.TILT -> "The phone is tipped about ${p["deg"] ?: "a few"} degrees. Let's straighten it."
            C.LIGHT_DRIFT -> if (p["direction"] == "bright") "Your face looks a bit too bright." else "Your face is a little dark. More light would help."
            C.AUDIO_SILENCE -> "I can't hear you yet. Is the microphone covered?"
            C.AUDIO_CLIPPING -> "That's a bit loud. Move the phone back a little."
            C.WIND -> "I can hear wind. Try shielding the microphone."
            C.KEEP_CLEAR_BLOCKED -> "You're covering the ${p["label"] ?: "background"}. Step aside a little."
            C.SHIFT_X -> "Just ${enDistance(p["metres"])} to your ${if (p["side"] == "left") "left" else "right"}."
            C.DISTANCE ->
                if (p["direction"] == "closer") "Come a little closer, about ${enDistance(p["metres"])}."
                else "Take a step back, about ${enDistance(p["metres"])}."
            C.RAISE_PHONE -> "Raise the phone just a little."
            C.LOWER_PHONE -> "Lower the phone just a little."
            C.ZOOMING -> if (p["direction"] == "in") "Zooming in." else "Zooming out."
            C.CALIBRATE -> "Stand still and stretch your arms out to the sides."
            C.REHEARSE -> "Show me a quick run of your performance."
            C.VERIFY -> "Lovely. Now do your biggest move once more."
            C.BACKLIT -> "The light's behind you. Turn so it falls on your face."
            C.SIDE_SHADOW -> "Turn a touch toward the light."
            C.COLOUR_CAST -> "The light is quite ${enTint(p["tint"])}. Daylight or a white bulb will look nicer."
            C.LOW_LIGHT -> "It's a bit dark here. Can you find more light?"
            C.POSE -> when (p["joint"]) {
                "shoulders" -> "Turn your shoulders a little toward me."
                "shoulders_away" -> "Turn your shoulders a little to the side."
                "chin" -> "Lift your chin just a little."
                "chin_down" -> "Drop your chin just a little."
                "weight" -> "Shift your weight to your back foot."
                "arms" -> "Let your arms relax."
                "arms_up" -> "Raise your arms."
                else -> "Adjust your pose just slightly."
            }
            C.READY -> "That's it. Hold right there."
            C.COUNTDOWN -> p["n"] ?: "Now."
            C.MIC_CLOSER -> "Bring the phone a little closer to the speaker."
            C.WIPE_LENS -> "The lens looks smudged. Give it a quick wipe."
            C.TAKE_DONE -> "That's a take. Let me check it."
            else -> "Let's check the camera."
        }
    }

    private fun enPart(part: String?): String = when (part) {
        null, "" -> "body"
        else -> part.replace('_', ' ')
    }

    private fun enTint(t: String?) = when (t) { "green" -> "green"; "blue" -> "blue"; else -> "orange" }

    private fun enDistance(metres: String?): String {
        val d = Units.spokenDistance(metres?.toDoubleOrNull() ?: Units.STEP_M)
        return when (d.kind) {
            StepKind.NONE, StepKind.HALF_STEP -> "half a step"
            StepKind.ONE_STEP -> "one step"
            StepKind.TWO_STEPS -> "two steps"
            StepKind.METRES -> "${fmtMetres(d.metres)} metres"
        }
    }

    // ---------------------------------------------------------------- Hindi

    /** A Hindi noun with grammatical gender, so adjectives and verbs agree. */
    private class HiNoun(val text: String, val feminine: Boolean) {
        val yourPossessive get() = if (feminine) "आपकी" else "आपका"
        val going get() = if (feminine) "जा रही है" else "जा रहा है"
        val notVisible get() = if (feminine) "दिख नहीं रही" else "दिख नहीं रहा"
    }

    private fun hiPart(part: String?): HiNoun {
        val side = when {
            part == null -> null
            part.startsWith("left_") -> "left"
            part.startsWith("right_") -> "right"
            else -> null
        }
        val base = part?.substringAfter('_', part) ?: "body"
        // Masculine: हाथ (hand), पैर (foot), सिर (head), शरीर (body). Feminine: बाँह (arm), टाँग (leg).
        val (noun, feminine) = when (base) {
            "hand" -> "हाथ" to false
            "foot" -> "पैर" to false
            "arm" -> "बाँह" to true
            "leg" -> "टाँग" to true
            "head" -> "सिर" to false
            else -> "शरीर" to false
        }
        val adj = when (side) {
            "left" -> if (feminine) "बाईं " else "बायाँ "
            "right" -> if (feminine) "दाईं " else "दायाँ "
            else -> ""
        }
        return HiNoun(adj + noun, feminine)
    }

    private fun hi(f: Finding): String {
        val p = f.params
        return when (f.code) {
            C.LIMB_OUT -> {
                val n = hiPart(p["part"])
                when (p["side"]) {
                    "left" -> "${n.yourPossessive} ${n.text} आपकी बाईं तरफ़ फ्रेम से बाहर ${n.going}।"
                    "right" -> "${n.yourPossessive} ${n.text} आपकी दाईं तरफ़ फ्रेम से बाहर ${n.going}।"
                    "top" -> "${n.yourPossessive} ${n.text} ऊपर की तरफ़ फ्रेम से बाहर ${n.going}।"
                    "bottom" -> "${n.yourPossessive} ${n.text} नीचे की तरफ़ फ्रेम से बाहर ${n.going}।"
                    else -> "${n.yourPossessive} ${n.text} ${n.notVisible}।"
                }
            }
            C.SUBJECT_LOST -> if (f.params["subject"] == "product") "वस्तु को फिर से चुनें।" else "आप दिख नहीं रहे। फ्रेम में वापस आइए।"
            C.PHONE_MOVED -> "फ़ोन हिल गया है। कृपया उसे देखिए।"
            C.TILT -> "फ़ोन ${p["deg"] ?: "थोड़ा"} डिग्री झुका है, सीधा कीजिए।"
            C.LIGHT_DRIFT -> if (p["direction"] == "bright") "आपके चेहरे पर रोशनी बहुत तेज़ है।" else "आपके चेहरे पर रोशनी कम है।"
            C.AUDIO_SILENCE -> "आपकी आवाज़ नहीं आ रही। माइक्रोफ़ोन देखिए।"
            C.AUDIO_CLIPPING -> "आवाज़ बहुत तेज़ है। फ़ोन थोड़ा दूर रखिए।"
            C.WIND -> "हवा की आवाज़ आ रही है। माइक्रोफ़ोन को ढकिए।"
            C.KEEP_CLEAR_BLOCKED -> "आप ${p["label"] ?: "पीछे के दृश्य"} के आगे हैं। थोड़ा हटिए।"
            C.SHIFT_X -> "${hiDistance(p["metres"])} अपनी ${if (p["side"] == "left") "बाईं" else "दाईं"} ओर जाइए।"
            C.DISTANCE ->
                if (p["direction"] == "closer") "लगभग ${hiDistance(p["metres"])} आगे आइए।"
                else "लगभग ${hiDistance(p["metres"])} पीछे जाइए।"
            C.RAISE_PHONE -> "फ़ोन थोड़ा ऊपर रखिए।"
            C.LOWER_PHONE -> "फ़ोन थोड़ा नीचे रखिए।"
            C.ZOOMING -> if (p["direction"] == "in") "ज़ूम इन हो रहा है।" else "ज़ूम आउट हो रहा है।"
            C.CALIBRATE -> "हाथ दोनों ओर फैलाकर स्थिर खड़े रहिए।"
            C.REHEARSE -> "अब अपनी परफ़ॉर्मेंस का छोटा अभ्यास कीजिए।"
            C.VERIFY -> "अब अपना सबसे बड़ा मूव एक बार फिर कीजिए।"
            C.BACKLIT -> "रोशनी पीछे से आ रही है, चेहरा रोशनी की ओर कीजिए।"
            C.SIDE_SHADOW -> "रोशनी की ओर थोड़ा मुड़िए।"
            C.COLOUR_CAST -> "रोशनी बहुत ${hiTint(p["tint"])} है; दिन की रोशनी या सफ़ेद बल्ब आज़माइए।"
            C.LOW_LIGHT -> "यहाँ बहुत अँधेरा है। ज़्यादा रोशनी में जाइए।"
            C.POSE -> when (p["joint"]) {
                "shoulders" -> "कंधे थोड़ा कैमरे की ओर घुमाइए।"
                "shoulders_away" -> "कंधे थोड़ा एक तरफ़ घुमाइए।"
                "chin" -> "ठुड्डी थोड़ा ऊपर कीजिए।"
                "chin_down" -> "ठुड्डी थोड़ा नीचे कीजिए।"
                "weight" -> "वज़न पिछले पैर पर डालिए।"
                "arms" -> "बाँहें ढीली छोड़िए।"
                "arms_up" -> "बाँहें ऊपर उठाइए।"
                else -> "मुद्रा थोड़ा बदलिए।"
            }
            C.READY -> "बिल्कुल सही, ऐसे ही रहिए।"
            C.COUNTDOWN -> hiNumber(p["n"])
            C.MIC_CLOSER -> "फ़ोन बोलने वाले के पास रखिए।"
            C.WIPE_LENS -> "कैमरे का लेंस साफ़ कीजिए।"
            C.TAKE_DONE -> "हो गया। रिकॉर्डिंग जाँच रहे हैं।"
            else -> "कृपया कैमरा देखिए।"
        }
    }

    private fun hiTint(t: String?) = when (t) { "green" -> "हरी"; "blue" -> "नीली"; else -> "नारंगी" }

    private fun hiDistance(metres: String?): String {
        val d = Units.spokenDistance(metres?.toDoubleOrNull() ?: Units.STEP_M)
        return when (d.kind) {
            StepKind.NONE, StepKind.HALF_STEP -> "आधा कदम"
            StepKind.ONE_STEP -> "एक कदम"
            StepKind.TWO_STEPS -> "दो कदम"
            StepKind.METRES -> "${fmtMetres(d.metres)} मीटर"
        }
    }

    private val HI_NUMBERS = listOf("शून्य", "एक", "दो", "तीन", "चार", "पाँच", "छह", "सात", "आठ", "नौ", "दस")

    private fun hiNumber(n: String?): String = n?.toIntOrNull()?.let { HI_NUMBERS.getOrNull(it) } ?: (n ?: "अब")

    private fun fmtMetres(m: Double): String = if (m % 1.0 == 0.0) m.toInt().toString() else m.toString()
}
