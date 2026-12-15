package com.rehearsecam.harness.eval

import com.rehearsecam.contracts.Profile
import com.rehearsecam.harness.runCli
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EvalTest {
    private val gen = SyntheticGenerator()

    @Test
    fun labelsFromTruthMarkTheSecondsAPartWasOut() {
        val take = gen.generate(Scenarios.byName("hand_out")!!)
        val l = SessionLabels.fromTruth(take, Profile.DANCE)
        assertEquals(listOf(3, 4), l.outOfFrameSeconds)
        assertEquals(8, l.durationS)
        assertTrue(SessionLabels.fromTruth(gen.generate(Scenarios.byName("clean")!!), Profile.DANCE).compliant)
        // subject_lost: gone 3.0–4.5 s.
        assertEquals(listOf(3, 4), SessionLabels.fromTruth(gen.generate(Scenarios.byName("subject_lost")!!), Profile.DANCE).outOfFrameSeconds)
    }

    @Test
    fun labelsRoundTripThroughJson() {
        val dir = Files.createTempDirectory("labels").toFile()
        try {
            val f = java.io.File(dir, "a.labels.json")
            val l = SessionLabels("a", Profile.SIGN, "A1", 12, listOf(1, 2, 7))
            SessionLabels.write(f, l)
            assertEquals(l, SessionLabels.read(f))
            assertEquals(f, SessionLabels.fileFor(java.io.File(dir, "a.jsonl")))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun intervalHelpers() {
        assertEquals(listOf(1000L to 3000L, 5000L to 6000L), Metrics.labelIntervals(listOf(2, 1, 5)))
        assertEquals(listOf(0L to 5L, 7L to 9L), Metrics.mergeOverlapping(listOf(3L to 5L, 0L to 4L, 7L to 9L)))
    }

    @Test
    fun metricsOnHandOutAndCleanArePerfect() {
        val sessions = listOf("clean", "hand_out", "subject_lost").map { n ->
            val take = gen.generate(Scenarios.byName(n)!!)
            LabelledSession(n, take.frames, SessionLabels.fromTruth(take, Profile.DANCE))
        }
        val m = Metrics.compute(sessions)
        assertEquals(3, m.sessions)
        assertEquals(1, m.compliantTakes)
        assertEquals(1.0, m.precision)
        assertEquals(1.0, m.recall)
        assertEquals(2, m.labelledEvents)
        assertTrue(m.subjectScale!! in 0.7..0.9, "scale ${m.subjectScale}")
    }

    @Test
    fun metricsCommandReadsAFolder() {
        val dir = Files.createTempDirectory("metrics").toFile()
        try {
            val out = ByteArrayOutputStream()
            assertEquals(0, runCli(listOf("generate", dir.path), PrintStream(out)))
            out.reset()
            assertEquals(0, runCli(listOf("metrics", dir.path), PrintStream(out, true, "UTF-8")))
            val text = out.toString("UTF-8")
            assertTrue(text.contains("Table 11 metrics over ${Scenarios.all.size} labelled sessions"), text)
            assertTrue(text.contains("Out-of-frame precision   100.0 %"), text)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun ablationOrdersTheConditionsAsTheReportPredicts() {
        val rows = Ablation().run().associateBy { it.condition }
        assertEquals(listOf("B0", "B1", "A1", "A2", "Full"), rows.keys.toList())
        val full = rows.getValue("Full")
        assertEquals(full.takes, full.compliantTakes, "every Full take compliant")
        assertEquals(1.0, full.inFrame, 1e-9)
        assertTrue(rows.getValue("B0").inFrame < rows.getValue("B1").inFrame, "guidance helps")
        assertTrue(rows.getValue("B1").compliantTakes < full.compliantTakes, "rehearsal helps")
        assertTrue(rows.getValue("A1").inFrame <= full.inFrame, "extrapolation helps or ties")
        // Max bounds keep everything in, but never frame tighter than percentiles.
        assertTrue(rows.getValue("A2").subjectScale <= full.subjectScale + 1e-6, "A2 ${rows.getValue("A2").subjectScale} vs Full ${full.subjectScale}")
    }

    @Test
    fun thresholdsFileMatchesTheCode() {
        val committed = java.io.File("../${Thresholds.FILE}").readText().replace("\r\n", "\n")
        assertEquals(Thresholds.markdown(), committed, "run: ./gradlew :engine:harness:run --args=thresholds")
    }
}
