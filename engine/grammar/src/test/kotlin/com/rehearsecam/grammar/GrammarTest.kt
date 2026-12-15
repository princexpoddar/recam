package com.rehearsecam.grammar

import com.rehearsecam.contracts.Command
import com.rehearsecam.contracts.Command.Again
import com.rehearsecam.contracts.Command.Check
import com.rehearsecam.contracts.Command.Closer
import com.rehearsecam.contracts.Command.Photos
import com.rehearsecam.contracts.Command.Rehearse
import com.rehearsecam.contracts.Command.Start
import com.rehearsecam.contracts.Command.Stop
import com.rehearsecam.contracts.Command.Wider
import kotlin.test.Test
import kotlin.test.assertEquals

class GrammarTest {
    private val cases: List<Pair<String, Command?>> = listOf(
        // English: the eight commands as the report lists them.
        "start" to Start, "stop" to Stop, "again" to Again, "five photos" to Photos(5),
        "rehearse" to Rehearse, "check" to Check, "closer" to Closer, "wider" to Wider,
        // English variants, fillers, punctuation and case.
        "Start recording!" to Start, "OK, let's go." to Start, "action" to Start,
        "Stop." to Stop, "cut" to Stop, "that's it" to Stop,
        "one more time" to Again, "do it again please" to Again, "retake" to Again,
        "let's rehearse" to Rehearse, "practice" to Rehearse,
        "how do I look?" to Check, "check the frame" to Check, "am I in frame" to Check,
        "zoom in" to Closer, "can you come closer" to Closer,
        "zoom out" to Wider, "go wide" to Wider, "wider shot" to Wider,
        "take 3 photos" to Photos(3), "three pictures" to Photos(3), "take a photo" to Photos(1), "photo" to Photos(1),
        "photos" to Photos(5), "click" to Photos(1), "10 shots" to Photos(10), "take ten pictures" to Photos(10),
        // Hindi (Devanagari), with nukta / chandrabindu spelled either way.
        "शुरू करो" to Start, "शुरू कीजिए" to Start, "रिकॉर्डिंग शुरू" to Start,
        "रुको" to Stop, "बंद करो" to Stop, "बस" to Stop, "हो गया" to Stop,
        "फिर से" to Again, "दोबारा" to Again, "एक बार और" to Again,
        "रिहर्सल करो" to Rehearse, "अभ्यास" to Rehearse,
        "चेक करो" to Check, "देखो" to Check,
        "पास से" to Closer, "ज़ूम इन" to Closer, "जूम इन करो" to Closer,
        "दूर से" to Wider, "ज़ूम आउट" to Wider, "चौड़ा करो" to Wider,
        "पाँच फ़ोटो" to Photos(5), "पांच फोटो लो" to Photos(5), "तीन तस्वीरें खींचो" to Photos(3), "फ़ोटो लो" to Photos(1),
        "कृपया दो फोटो" to Photos(2),
        // Romanised Hindi as recognisers return it.
        "shuru karo" to Start, "chalu karo" to Start, "ruko" to Stop, "band karo" to Stop, "bas" to Stop,
        "phir se" to Again, "dobara" to Again, "rehearsal karo" to Rehearse, "check karo" to Check,
        "paas se" to Closer, "zoom out karo" to Wider, "door se" to Wider,
        "paanch photo" to Photos(5), "teen photo khincho" to Photos(3), "do photo lo" to Photos(2),
        // Not grammar commands: they go to the LLM intent parser.
        "" to null, "   " to null, "what's the weather" to null, "don't stop the music" to null,
        "make it look cinematic" to null, "stop the recording after the chorus ends" to null,
        "move the light to the left" to null, "photos of my dog" to null, "fifty photos" to null, "0 photos" to null,
        "25 photos" to null, "start and stop" to null, "photo photo" to null,
    )

    @Test
    fun everyCaseParses() {
        val wrong = cases.filter { (text, want) -> Grammar.parse(text) != want }
            .map { (text, want) -> "\"$text\": want $want, got ${Grammar.parse(text)}" }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun normalisationFoldsNuktaAndChandrabindu() {
        assertEquals(Grammar.tokens("पांच फोटो"), Grammar.tokens("पाँच फ़ोटो"))
        assertEquals(listOf("check", "frame"), Grammar.tokens("Check, frame!"))
    }
}
