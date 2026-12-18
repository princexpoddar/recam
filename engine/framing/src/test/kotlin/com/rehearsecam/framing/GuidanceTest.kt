package com.rehearsecam.framing

import com.rehearsecam.contracts.Finding
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Priority
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GuidanceTest {
    private fun f(code: String, vararg params: Pair<String, String>, severity: Priority = Priority.GUIDANCE) =
        Finding(code, severity, mapOf(*params))

    private fun en(code: String, vararg params: Pair<String, String>) = Templates.render(f(code, *params), Lang.EN)
    private fun hi(code: String, vararg params: Pair<String, String>) = Templates.render(f(code, *params), Lang.HI)

    private val devanagari = Regex("[\\u0900-\\u097F]")

    @Test
    fun everyCodeRendersInBothLanguages() {
        for (code in FindingCodes.ALL) {
            val e = en(code)
            val h = hi(code)
            assertTrue(e.isNotBlank() && h.isNotBlank(), code)
            assertTrue(!e.contains('{') && !h.contains('{') && !e.contains("null") && !h.contains("null"), "$code: $e / $h")
            assertTrue(devanagari.containsMatchIn(h), "$code Hindi: $h")
            assertTrue(e.split(' ').size <= 18, "$code is short enough to speak: $e")
            assertTrue(e != "Let's check the camera.", "$code has its own English template")
            assertTrue(h != "कृपया कैमरा देखिए।", "$code has its own Hindi template")
        }
        assertEquals("Let's check the camera.", en("NO_SUCH_CODE"))
        assertEquals("कृपया कैमरा देखिए।", hi("NO_SUCH_CODE"))
    }

    @Test
    fun appendixCExamples() {
        assertEquals("Just one step to your right.", en(FindingCodes.SHIFT_X, "metres" to "0.6", "side" to "right"))
        assertEquals("एक कदम अपनी दाईं ओर जाइए।", hi(FindingCodes.SHIFT_X, "metres" to "0.6", "side" to "right"))
        assertEquals("Take a step back, about two steps.", en(FindingCodes.DISTANCE, "metres" to "1.1", "direction" to "back"))
        assertEquals("लगभग दो कदम पीछे जाइए।", hi(FindingCodes.DISTANCE, "metres" to "1.1", "direction" to "back"))
        assertEquals("Bring your left hand in a little. It's slipping out on your left.", en(FindingCodes.LIMB_OUT, "part" to "left_hand", "side" to "left"))
        assertEquals("The phone is tipped about 3 degrees. Let's straighten it.", en(FindingCodes.TILT, "deg" to "3"))
        assertEquals("फ़ोन 3 डिग्री झुका है, सीधा कीजिए।", hi(FindingCodes.TILT, "deg" to "3"))
        assertEquals("The light's behind you. Turn so it falls on your face.", en(FindingCodes.BACKLIT))
        assertEquals("Turn your shoulders a little toward me.", en(FindingCodes.POSE, "joint" to "shoulders"))
        assertEquals("कंधे थोड़ा कैमरे की ओर घुमाइए।", hi(FindingCodes.POSE, "joint" to "shoulders"))
        assertEquals("That's it. Hold right there.", en(FindingCodes.READY))
        assertEquals("बिल्कुल सही, ऐसे ही रहिए।", hi(FindingCodes.READY))
    }

    @Test
    fun distancesUseStepsThenMetres() {
        assertEquals("Take a step back, about half a step.", en(FindingCodes.DISTANCE, "metres" to "0.3"))
        assertEquals("Take a step back, about 2.5 metres.", en(FindingCodes.DISTANCE, "metres" to "2.6"))
        assertEquals("Take a step back, about 2 metres.", en(FindingCodes.DISTANCE, "metres" to "1.9"))
        assertEquals("Come a little closer, about one step.", en(FindingCodes.DISTANCE, "metres" to "0.7", "direction" to "closer"))
        assertEquals("लगभग 2.5 मीटर पीछे जाइए।", hi(FindingCodes.DISTANCE, "metres" to "2.6"))
    }

    @Test
    fun limbOutCoversEveryEdge() {
        assertEquals("Your right foot is slipping out at the bottom.", en(FindingCodes.LIMB_OUT, "part" to "right_foot", "side" to "bottom"))
        assertEquals("Your head is slipping out at the top.", en(FindingCodes.LIMB_OUT, "part" to "head", "side" to "top"))
        assertEquals("I've lost your left leg. Bring it back into view.", en(FindingCodes.LIMB_OUT, "part" to "left_leg", "side" to "hidden"))
    }

    @Test
    fun hindiAgreesWithTheGenderOfThePart() {
        // हाथ (hand) is masculine; बाँह (arm) and टाँग (leg) are feminine.
        assertEquals("आपका बायाँ हाथ आपकी बाईं तरफ़ फ्रेम से बाहर जा रहा है।", hi(FindingCodes.LIMB_OUT, "part" to "left_hand", "side" to "left"))
        assertEquals("आपकी दाईं बाँह आपकी दाईं तरफ़ फ्रेम से बाहर जा रही है।", hi(FindingCodes.LIMB_OUT, "part" to "right_arm", "side" to "right"))
        assertEquals("आपकी बाईं टाँग दिख नहीं रही।", hi(FindingCodes.LIMB_OUT, "part" to "left_leg", "side" to "hidden"))
        assertEquals("आपका सिर ऊपर की तरफ़ फ्रेम से बाहर जा रहा है।", hi(FindingCodes.LIMB_OUT, "part" to "head", "side" to "top"))
    }

    @Test
    fun countdownSpeaksNumbers() {
        assertEquals("3", en(FindingCodes.COUNTDOWN, "n" to "3"))
        assertEquals("तीन", hi(FindingCodes.COUNTDOWN, "n" to "3"))
    }

    // ---------------------------------------------------------------- rate limiting

    private val s = 1_000_000_000L

    @Test
    fun infoIsNeverSpoken() {
        val sp = Speaker(Lang.EN, AlertPolicy.EARCON)
        assertTrue(sp.select(listOf(f(FindingCodes.LIMB_OUT, "part" to "head", severity = Priority.INFO)), 0, SessionState.SETUP).isEmpty())
    }

    @Test
    fun guidanceIsLimitedToOneEveryTwoAndAHalfSeconds() {
        val sp = Speaker(Lang.EN, AlertPolicy.EARCON)
        val a = f(FindingCodes.LIMB_OUT, "part" to "left_hand", "side" to "left")
        val b = f(FindingCodes.TILT, "deg" to "3")
        assertEquals(FindingCodes.LIMB_OUT, sp.select(listOf(a, b), 0, SessionState.SETUP).single().findingCode)
        assertTrue(sp.select(listOf(a, b), 1 * s, SessionState.SETUP).isEmpty(), "gap not over")
        // The held-back message is said once the gap is over, and the first one is not repeated.
        assertEquals(FindingCodes.TILT, sp.select(listOf(a, b), 5 * s / 2, SessionState.SETUP).single().findingCode)
        assertTrue(sp.select(listOf(a, b), 6 * s, SessionState.SETUP).isEmpty(), "both said, both still active")
        // After the repeat interval the first one may be said again.
        assertEquals(FindingCodes.LIMB_OUT, sp.select(listOf(a, b), 10 * s, SessionState.SETUP).single().findingCode)
    }

    @Test
    fun criticalBypassesTheGapAndComesFirst() {
        val sp = Speaker(Lang.EN, AlertPolicy.EARCON)
        val g = f(FindingCodes.TILT, "deg" to "3")
        val c = f(FindingCodes.SUBJECT_LOST, severity = Priority.CRITICAL)
        sp.select(listOf(g), 0, SessionState.SETUP)
        val u = sp.select(listOf(g, c), s / 2, SessionState.SETUP).single()
        assertEquals(FindingCodes.SUBJECT_LOST, u.findingCode)
        assertEquals(Priority.CRITICAL, u.priority)
    }

    @Test
    fun aMessageThatClearsCanBeSaidAgainWhenItReturns() {
        val sp = Speaker(Lang.EN, AlertPolicy.EARCON)
        val a = f(FindingCodes.LIMB_OUT, "part" to "left_hand", "side" to "left")
        assertEquals(1, sp.select(listOf(a), 0, SessionState.SETUP).size)
        assertTrue(sp.select(emptyList(), 1 * s, SessionState.SETUP).isEmpty())
        assertEquals(1, sp.select(listOf(a), 3 * s, SessionState.SETUP).size)
    }

    @Test
    fun travelIsQuietDuringCaptureExceptForCritical() {
        val sp = Speaker(Lang.EN, AlertPolicy.SPOKEN_BEFORE_CAPTURE)
        assertTrue(sp.select(listOf(f(FindingCodes.TILT, "deg" to "3")), 0, SessionState.CAPTURE).isEmpty())
        assertEquals(1, sp.select(listOf(f(FindingCodes.PHONE_MOVED, severity = Priority.CRITICAL)), 0, SessionState.CAPTURE).size)
        assertEquals(1, sp.select(listOf(f(FindingCodes.TILT, "deg" to "3")), 0, SessionState.SETUP).size)
    }

    @Test
    fun handOutFixtureProducesOneSpokenAlertInHindi() {
        val sc = Scenarios.byName("hand_out")!!
        val framing = Framing(ShotSpec(Profile.DANCE, emptyList(), emptyMap(), landscape = true), Lang.HI)
        val said = SyntheticGenerator().generate(sc).frames.flatMap { fr ->
            framing.update(fr, SessionState.SETUP).utterances.map { fr.tNanos / 1e9 to it }
        }
        assertEquals(1, said.size)
        assertEquals(4.0, said.single().first, 1e-6)
        assertEquals("आपका बायाँ हाथ आपकी बाईं तरफ़ फ्रेम से बाहर जा रहा है।", said.single().second.text)
    }

    @Test
    fun danceTakeSaysNothing() {
        for (name in listOf("hand_out", "subject_lost", "phone_bump", "dance_armsweep")) {
            val framing = Framing(ShotSpec(Profile.DANCE, emptyList(), emptyMap(), landscape = true))
            val said = SyntheticGenerator().generate(Scenarios.byName(name)!!).frames.flatMap { framing.update(it, SessionState.CAPTURE).utterances }
            assertTrue(said.isEmpty(), "$name: $said")
        }
    }
}
