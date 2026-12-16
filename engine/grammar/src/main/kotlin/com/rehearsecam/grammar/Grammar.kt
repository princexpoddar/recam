package com.rehearsecam.grammar

import com.rehearsecam.contracts.Command
import java.text.Normalizer

/**
 * The fixed voice grammar (report §5.8): "start", "stop", "again", "five photos", "rehearse", "check", "closer",
 * "wider", in English, Hindi (Devanagari) and romanised Hindi as speech recognisers return it. Only short, whole
 * utterances match; anything else returns null and goes to the LLM intent parser, so a sentence that merely contains
 * a command word ("don't stop the music") is never taken as a command.
 */
object Grammar {
    /** Phrases for the hands-free acoustic decoder. Push-to-talk uses open dictation. */
    fun speechPhrases(language: String): List<String> {
        val hindi = language == "hi"
        fun matchesLanguage(word: String) = word.any { it in '\u0900'..'\u097f' } == hindi
        return buildSet {
            addAll(if (hindi) hindiPhrases.values.flatten().filter(::matchesLanguage) else englishPhrases.values.flatten())
            if (hindi) {
                add("फोटो लो")
                for (number in NUMBERS.keys.filter(::matchesLanguage)) add("$number फोटो लो")
            } else {
                addAll(listOf("take a photo", "take a picture", "take photos", "click", "snap"))
                for (number in listOf("one","two","three","four","five","six","seven","eight","nine","ten")) {
                    for (noun in listOf("photos", "pictures")) add("take $number $noun")
                }
            }
            add("[unk]") // Let the decoder reject speech outside the camera vocabulary.
        }.toList()
    }
    /** Longest utterance (after dropping fillers) that can still be a grammar command. */
    private const val MAX_TOKENS = 4

    fun parse(text: String): Command? {
        val tokens = tokens(text).filter { it !in FILLERS }
        if (tokens.isEmpty() || tokens.size > MAX_TOKENS) return null
        PHRASES[tokens.joinToString(" ")]?.let { return it }
        // Polite verb endings ("shuru karo", "चेक कीजिए") carry no meaning here.
        val core = tokens.dropLastWhile { it in VERB_ENDINGS }
        if (core.isNotEmpty()) PHRASES[core.joinToString(" ")]?.let { return it }
        return photos(tokens)
    }

    /** "five photos", "take 3 pictures", "पाँच फ़ोटो लो", "teen photo khincho", "take a photo", "click". */
    private fun photos(tokens: List<String>): Command? {
        val rest = tokens.filter { it !in PHOTO_VERBS && it !in VERB_ENDINGS }
        val nouns = rest.filter { it in PHOTO_NOUNS }
        if (nouns.size > 1) return null
        val others = rest - nouns.toSet()
        if (nouns.isEmpty()) return if (rest.isEmpty() && tokens.any { it in SNAP_WORDS }) Command.Photos(1) else null
        if (others.size > 1) return null
        val n = when (val o = others.singleOrNull()) {
            null -> if (nouns.single() in PLURAL_NOUNS) DEFAULT_BURST else 1
            else -> NUMBERS[o] ?: o.toIntOrNull() ?: return null
        }
        return if (n in 1..MAX_PHOTOS) Command.Photos(n) else null
    }

    /** Lower case, NFC, nukta and chandrabindu folded (फ़ → फ, पाँच → पांच), punctuation removed. */
    internal fun tokens(text: String): List<String> {
        val s = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC)
            .let { Normalizer.normalize(it, Normalizer.Form.NFD) }
            .replace("़", "")      // nukta
            .replace('ँ', 'ं') // chandrabindu → anusvara
            .let { Normalizer.normalize(it, Normalizer.Form.NFC) }
            .replace("'", "").replace("’", "")
            .replace(Regex("[\\p{Punct}।॥“”]"), " ")
        return s.split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    private const val DEFAULT_BURST = 5
    private const val MAX_PHOTOS = 20

    private fun norm(p: String) = tokens(p).joinToString(" ")
    private fun normSet(vararg p: String) = p.map(::norm).toSet()

    private val FILLERS = normSet(
        "please", "ok", "okay", "hey", "now", "camera", "the", "a", "an", "just", "can", "you", "could", "lets", "let", "us",
        "कृपया", "जरा", "अब", "अभी", "ना", "न", "जी", "भाई", "kripya", "zara", "jara", "ab", "abhi", "na", "ji", "bhai", "plz", "pls",
    )

    private val VERB_ENDINGS = normSet(
        "करो", "करें", "करिए", "कीजिए", "कर", "करना", "karo", "karen", "karein", "kariye", "kijiye", "kar", "karna",
    )

    private val PHOTO_VERBS = normSet("take", "click", "snap", "shoot", "लो", "लीजिए", "खींचो", "खींचिए", "lo", "lijiye", "khincho", "khicho", "kheencho")
    private val SNAP_WORDS = normSet("click", "snap")
    private val PLURAL_NOUNS = normSet("photos", "pictures", "pics", "shots", "photographs", "फोटोज", "तस्वीरें", "photos")
    private val PHOTO_NOUNS = PLURAL_NOUNS + normSet("photo", "picture", "pic", "shot", "photograph", "selfie", "फोटो", "तस्वीर", "foto")

    private val NUMBERS: Map<String, Int> = listOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "एक" to 1, "दो" to 2, "तीन" to 3, "चार" to 4, "पांच" to 5, "छह" to 6, "छः" to 6, "सात" to 7, "आठ" to 8, "नौ" to 9, "दस" to 10,
        "ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "chhah" to 6,
        "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10,
    ).associate { (k, v) -> norm(k) to v }

    private val englishPhrases = mapOf(
        Command.Start to normSet("start", "start recording", "record", "action", "go", "begin", "roll", "start now", "recording start"),
        Command.Stop to normSet("stop", "stop recording", "cut", "end", "finish", "end recording", "thats it"),
        Command.Again to normSet("again", "one more", "one more time", "once more", "retake", "redo", "take again", "do it again", "another take"),
        Command.Rehearse to normSet("rehearse", "rehearsal", "practice", "practise", "dry run", "start rehearsal", "rehearse first"),
        Command.Check to normSet("check", "check frame", "check framing", "check me", "how do i look", "am i in frame", "am i in the frame"),
        Command.Closer to normSet("closer", "zoom in", "come closer", "tighter", "get closer", "move closer"),
        Command.Wider to normSet("wider", "zoom out", "go wide", "wide", "wider shot", "show more", "pull back"),
    )

    private val hindiPhrases = mapOf(
        Command.Start to normSet("शुरू", "शुरू करो", "चालू", "रिकॉर्ड", "रिकॉर्डिंग शुरू", "रिकॉर्ड करो", "shuru", "chalu", "chaalu", "record karo", "recording shuru"),
        Command.Stop to normSet("रुको", "रोको", "रुकिए", "बंद", "बंद करो", "बस", "हो गया", "ruko", "roko", "rukiye", "band", "bas", "ho gaya", "khatam"),
        Command.Again to normSet("फिर से", "दोबारा", "एक बार और", "फिर", "phir se", "fir se", "dobara", "dubara", "ek baar aur", "ek bar aur"),
        Command.Rehearse to normSet("रिहर्सल", "अभ्यास", "प्रैक्टिस", "rehearsal karo", "riharsal", "abhyas", "practice karo"),
        Command.Check to normSet("चेक", "जांच", "देखो", "फ्रेम चेक", "check karo", "jaanch", "jaanch karo", "dekho", "frame check"),
        Command.Closer to normSet("पास", "पास से", "नजदीक", "जूम इन", "paas", "paas se", "pass se", "nazdeek", "najdik", "zoom in karo"),
        Command.Wider to normSet("दूर से", "जूम आउट", "चौड़ा", "door se", "dur se", "zoom out karo", "wide karo"),
    )

    private val PHRASES: Map<String, Command> = buildMap {
        for (language in listOf(englishPhrases, hindiPhrases)) {
            for ((command, aliases) in language) for (alias in aliases) put(alias, command)
        }
    }
}
