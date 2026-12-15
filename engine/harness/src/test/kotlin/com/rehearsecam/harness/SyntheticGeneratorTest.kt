package com.rehearsecam.harness

import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Lang
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState
import com.rehearsecam.engine.DefaultEngine
import com.rehearsecam.harness.synthetic.Bp
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import com.rehearsecam.harness.synthetic.SyntheticTake
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyntheticGeneratorTest {
    private val gen = SyntheticGenerator()
    private fun take(name: String): SyntheticTake = gen.generate(assertNotNull(Scenarios.byName(name)))
    private fun FrameObs.t() = tNanos / 1e9
    private fun FrameObs.inView(i: Int) = pose!![i].visibility >= 0.5f
    private fun inFrame(x: Float, y: Float) = x in 0f..1f && y in 0f..1f

    @Test
    fun everyScenarioIsDeterministicAndWellFormed() {
        for (s in Scenarios.all) {
            val a = gen.generate(s)
            assertEquals(a.frames, gen.generate(s).frames, "${s.name} must be deterministic")
            assertEquals((s.durationS * 15).toInt(), a.frames.size, s.name)
            assertTrue(a.frames.zipWithNext().all { (p, q) -> q.tNanos > p.tNanos }, "${s.name} timestamps increase")
            for (f in a.frames) {
                f.pose?.let { assertEquals(33, it.size) }
                f.poseWorld?.let { assertEquals(33, it.size) }
                f.hands.forEach { assertEquals(21, it.landmarks.size) }
            }
        }
    }

    @Test
    fun subjectsLeftAppearsOnImageRightForTheRearCamera() {
        val f = take("clean").frames.first()
        val pose = f.pose!!
        assertTrue(pose[Bp.LEFT_SHOULDER].x > pose[Bp.RIGHT_SHOULDER].x)
        assertTrue(pose[Bp.LEFT_HIP].x > pose[Bp.RIGHT_HIP].x)
        assertTrue(pose[Bp.NOSE].y < pose[Bp.LEFT_HIP].y, "image y points down")
    }

    @Test
    fun cleanTakeIsFullyInFrame() {
        val t = take("clean")
        assertTrue(t.frames.all { f -> f.pose!!.all { it.visibility >= 0.5f } })
        assertTrue(t.frames.all { it.face != null && it.hands.size == 2 })
    }

    @Test
    fun tposeHoldsArmsHorizontalInFrame() {
        val last = take("tpose").frames.last()
        val p = last.pose!!
        assertTrue(p.all { it.visibility >= 0.5f })
        assertEquals(p[Bp.LEFT_SHOULDER].y, p[Bp.LEFT_WRIST].y, 0.02f)
        assertEquals(p[Bp.RIGHT_SHOULDER].y, p[Bp.RIGHT_WRIST].y, 0.02f)
    }

    @Test
    fun armSweepPushesTheRightWristOutOfTheLeftEdge() {
        val t = take("dance_armsweep")
        val out = t.frames.indices.filter { i -> !t.frames[i].inView(Bp.RIGHT_WRIST) }
        assertTrue(out.isNotEmpty(), "the wrist must leave the frame")
        // At rest (start of each 3 s sweep, every 45 frames) the wrist is back in view.
        assertTrue(t.frames.indices.filter { it % 45 == 0 }.all { t.frames[it].inView(Bp.RIGHT_WRIST) }, "in view at rest")
        // The true wrist is beyond the left edge while it is reported as not visible.
        assertTrue(out.all { i -> t.truth[i]!![Bp.RIGHT_WRIST].x < 0.02f })
        // The elbow, its parent joint, stays visible: what B5's extrapolation needs.
        assertTrue(out.all { i -> t.frames[i].inView(Bp.RIGHT_ELBOW) })
    }

    @Test
    fun sideStepTakesTheLeftWristPastTheRightEdgeAndBack() {
        val f = take("side_step").frames
        assertTrue(f.any { !it.inView(Bp.LEFT_WRIST) })
        assertTrue(f.first().inView(Bp.LEFT_WRIST) && f.last().inView(Bp.LEFT_WRIST))
    }

    @Test
    fun jumpLiftsTheHandsOutThroughTheTop() {
        val t = take("jump")
        val outIdx = t.frames.indices.filter { !t.frames[it].inView(Bp.LEFT_WRIST) }
        assertTrue(outIdx.isNotEmpty())
        assertTrue(outIdx.all { t.truth[it]!![Bp.LEFT_WRIST].y < 0f })
    }

    @Test
    fun handOutLastsTwoSecondsOnTheLeftHand() {
        val f = take("hand_out").frames
        val out = f.filter { !it.inView(Bp.LEFT_WRIST) }
        assertEquals(30, out.size, "2 s at 15 Hz")
        assertTrue(out.all { it.t() >= 3.0 && it.t() < 5.0 })
        assertTrue(f.all { it.inView(Bp.RIGHT_WRIST) })
        assertTrue(out.all { fr -> fr.hands.none { it.isLeft } }, "no hand detection for an out-of-frame hand")
    }

    @Test
    fun subjectLostHasNoPoseForOnePointFiveSeconds() {
        val f = take("subject_lost").frames
        val lost = f.filter { it.pose == null }
        assertEquals(23, lost.size) // 3.0 ≤ t < 4.5 at 15 Hz → frames 45..67
        assertTrue(lost.all { it.face == null && it.hands.isEmpty() && it.poseWorld == null })
    }

    @Test
    fun phoneBumpHasOneShockFrameThenATiltedImage() {
        val f = take("phone_bump").frames
        val shocks = f.filter { it.imu.shock }
        assertEquals(1, shocks.size)
        assertEquals(4.0, shocks.single().t(), 1e-6)
        assertTrue(shocks.single().imu.gyroMag > 2f)
        assertTrue(f.last().imu.rollDeg > 2.5f)
        // Shoulders were level before; after the bump the line between them tilts in the image
        // (noise-free truth: 2.9° over a 0.4 m shoulder span ≈ 0.009 of image height).
        val truth = take("phone_bump").truth
        val before = truth.first()!!
        val after = truth.last()!!
        assertEquals(0f, before[Bp.LEFT_SHOULDER].y - before[Bp.RIGHT_SHOULDER].y, 0.001f)
        assertTrue(after[Bp.LEFT_SHOULDER].y - after[Bp.RIGHT_SHOULDER].y > 0.007f)
    }

    @Test
    fun darkAndBacklitScenesHaveTheirLighting() {
        val dark = take("dark_scene").frames.first()
        assertTrue(dark.luma.global < 0.15f && dark.sharpness < 60f)
        val back = take("backlit").frames.first()
        assertTrue(back.luma.background - back.luma.face!! > 0.25f && back.luma.face!! < 0.35f)
    }

    @Test
    fun faceDisappearsWithTheSubject() {
        val f = take("subject_lost").frames
        assertNull(f.first { it.pose == null }.face)
        assertTrue(inFrame(f.first().face!!.box.x0, f.first().face!!.box.y0))
    }

    @Test
    fun jsonLinesFilesRoundTrip() {
        val dir = Files.createTempDirectory("rehearsecam").toFile()
        try {
            val frames = take("dance_armsweep").frames
            val file = File(dir, "s.jsonl")
            SessionIo.write(file, frames)
            assertEquals(frames.size, file.readLines().count { it.isNotBlank() })
            assertEquals(frames, SessionIo.read(file))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cliGeneratesFixturesAndReplaysOneLinePerFrame() {
        val dir = Files.createTempDirectory("rehearsecam").toFile()
        try {
            val buf = ByteArrayOutputStream()
            assertEquals(0, runCli(listOf("generate", dir.path), PrintStream(buf)))
            assertEquals(Scenarios.all.map { "${it.name}.jsonl" }.sorted(), dir.list()!!.filter { it.endsWith(".jsonl") }.sorted())
            assertEquals(Scenarios.all.size, dir.list()!!.count { it.endsWith(".labels.json") })

            val out = ByteArrayOutputStream()
            val file = File(dir, "dance_armsweep.jsonl")
            assertEquals(0, runCli(listOf(file.path), PrintStream(out)))
            val lines = out.toString().lines()
            assertEquals(150, lines.count { it.startsWith("#") })
            assertTrue(lines.first().contains("profile=DANCE"))
            assertTrue(lines.any { it.startsWith("Summary: 150 frames") })

            assertEquals(1, runCli(listOf(File(dir, "missing.jsonl").path), PrintStream(ByteArrayOutputStream())))
            assertEquals(2, runCli(listOf(file.path, "--profile", "OPERA"), PrintStream(ByteArrayOutputStream())))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun replayCallsTheEngineOncePerFrame() {
        val frames = take("clean").frames
        val engine = DefaultEngine().apply { configure(Defaults.shotSpec(Profile.DANCE), Defaults.device, Lang.EN) }
        val decisions = replay(engine, frames, SessionState.CAPTURE, PrintStream(ByteArrayOutputStream()))
        assertEquals(frames.size, decisions.size)
    }

    @Test
    fun poseTemplateResourceMatchesTheGenerator() {
        val committed = java.io.File("../${com.rehearsecam.harness.synthetic.PoseTemplates.RESOURCE}").readText().replace("\r\n", "\n")
        assertEquals(com.rehearsecam.harness.synthetic.PoseTemplates.json(), committed, "run: ./gradlew :engine:harness:run --args=templates")
    }

    @Test
    fun shoulderYawTurnsTheUpperBodyOnly() {
        val sc = Scenarios.byName("shoulder_turned")!!
        val w = SyntheticGenerator().generate(sc).frames[0].poseWorld!!
        assertTrue(w[11].z < -0.1f && w[12].z > 0.1f, "left shoulder toward the camera")
        assertEquals(0f, w[23].z); assertEquals(0f, w[24].z)
    }
}
