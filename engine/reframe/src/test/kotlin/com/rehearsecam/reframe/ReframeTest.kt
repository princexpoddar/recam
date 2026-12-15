package com.rehearsecam.reframe

import com.rehearsecam.contracts.Aspect
import com.rehearsecam.contracts.FrameObs
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.ShotSpec
import com.rehearsecam.core.boundingBox
import com.rehearsecam.framing.Profiles
import com.rehearsecam.harness.synthetic.Scenarios
import com.rehearsecam.harness.synthetic.SyntheticGenerator
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReframeTest {
    private val gen = SyntheticGenerator()
    private fun frames(name: String) = gen.generate(Scenarios.byName(name)!!).frames
    private fun spec(p: Profile = Profile.DANCE) = Profiles.forShot(ShotSpec(p, emptyList(), emptyMap(), landscape = true))

    // ---------------------------------------------------------------- solver

    @Test
    fun bandedSolveMatchesADenseSolve() {
        val s = PathSolver(alpha = 3.0, beta = 7.0)
        val n = 9
        val r = Random(1)
        val w = DoubleArray(n) { 0.5 + r.nextDouble() }
        val y = DoubleArray(n) { r.nextDouble() }
        val x = s.solvePenta(w, y)
        // Residual of the normal equations, assembled densely.
        val a = Array(n) { DoubleArray(n) }
        for (i in 0 until n) a[i][i] += w[i]
        for (t in 1 until n) { a[t][t] += 3.0; a[t - 1][t - 1] += 3.0; a[t][t - 1] -= 3.0; a[t - 1][t] -= 3.0 }
        for (t in 1 until n - 1) {
            val idx = intArrayOf(t - 1, t, t + 1); val c = doubleArrayOf(1.0, -2.0, 1.0)
            for (i in 0..2) for (j in 0..2) a[idx[i]][idx[j]] += 7.0 * c[i] * c[j]
        }
        for (i in 0 until n) assertEquals(w[i] * y[i], (0 until n).sumOf { a[i][it] * x[it] }, 1e-9)
    }

    @Test
    fun deadZoneHoldsTheCameraStill() {
        val n = 300
        val g = DoubleArray(n) { 0.5 + 0.04 * sin(it / 7.0) } // wanders ±0.04 inside a ±0.05 dead zone
        val c = PathSolver().solve(g, 0.05, DoubleArray(n) { 0.0 }, DoubleArray(n) { 1.0 })
        assertTrue(c.max() - c.min() < 1e-3, "moved ${c.max() - c.min()}")
    }

    @Test
    fun largeMovesAreFollowedSmoothlyAndAnticipated() {
        val n = 300
        val g = DoubleArray(n) { if (it < 150) 0.3 else 0.7 } // a sudden step at frame 150
        val c = PathSolver().solve(g, 0.05, DoubleArray(n) { 0.0 }, DoubleArray(n) { 1.0 })
        assertTrue(abs(c[0] - 0.3) <= 0.05 + 1e-3 && abs(c[n - 1] - 0.7) <= 0.05 + 1e-3)
        assertTrue(c[140] > 0.36, "starts moving before the step (non-causal): ${c[140]}")
        assertTrue(Reframer.maxJerk(c) < 0.01, "jerk ${Reframer.maxJerk(c)}")
        assertTrue(c.all { it in (0.3 - 0.05 - 0.01)..(0.7 + 0.05 + 0.01) }, "overshoot stays within 1 % of the dead zone: ${c.min()}..${c.max()}")
    }

    @Test
    fun boundsAreRespected() {
        val n = 100
        val g = DoubleArray(n) { 0.95 }
        val c = PathSolver().solve(g, 0.02, DoubleArray(n) { 0.2 }, DoubleArray(n) { 0.8 }, hardLo = 0.2, hardHi = 0.8)
        assertTrue(c.all { it in 0.2..0.8 })
        assertEquals(0.8, c[50], 1e-3)
    }

    @Test
    fun fiveMinutesAt15HzSolvesInUnderASecond() {
        val n = 5 * 60 * 15
        val r = Random(3)
        var x = 0.5
        val g = DoubleArray(n) { x = (x + r.nextGaussian() * 0.01).coerceIn(0.2, 0.8); x }
        val s = PathSolver()
        s.solve(g.copyOf(200), 0.05, DoubleArray(200) { 0.1 }, DoubleArray(200) { 0.9 }) // warm-up
        val t0 = System.nanoTime()
        val c = s.solve(g, 0.05, DoubleArray(n) { 0.1 }, DoubleArray(n) { 0.9 })
        val ms = (System.nanoTime() - t0) / 1e6
        assertEquals(n, c.size)
        assertTrue(ms < 1000, "took $ms ms in ${s.lastIterations} iterations")
    }

    // ---------------------------------------------------------------- reframer

    @Test
    fun verticalReelFollowsTheSideStep() {
        val take = frames("side_step") // steps 1.2 m right over 1–3 s, holds, steps back 6–8 s
        val keys = Reframer(spec()).solve(take, Aspect.VERTICAL_9_16, 1920, 1080)
        assertEquals(take.size, keys.size)
        val k0 = keys.first()
        assertTrue(keys.all { it.w == k0.w && it.h == k0.h }, "fixed crop size")
        assertEquals(9.0 / 16.0, (k0.w * 1920.0) / (k0.h * 1080.0), 1e-3)
        assertTrue(keys.all { it.cx - it.w / 2 >= -1e-4 && it.cx + it.w / 2 <= 1 + 1e-4 && it.cy - it.h / 2 >= -1e-4 && it.cy + it.h / 2 <= 1 + 1e-4 }, "crop inside the source")
        fun at(s: Double) = keys[(s * 15).toInt()].cx
        assertTrue(at(4.5) > at(0.5) + 0.2, "follows: ${at(0.5)} → ${at(4.5)}")
        assertTrue(abs(at(9.0 - 1.0 / 15) - at(0.5)) < 0.05, "returns")
        val cx = keys.map { it.cx.toDouble() }.toDoubleArray()
        assertTrue(Reframer.maxJerk(cx) < 0.005, "smooth: ${Reframer.maxJerk(cx)}")
        // The body (not the arm crossing the source edge) stays inside the crop.
        val bodyIdx = listOf(0, 11, 12, 23, 24, 27, 28)
        val inside = take.indices.count { t ->
            val b = boundingBox(bodyIdx.map { take[t].pose!![it] })!!
            val k = keys[t]
            b.x0 >= k.cx - k.w / 2 - 0.01f && b.x1 <= k.cx + k.w / 2 + 0.01f
        }
        assertTrue(inside >= take.size * 0.97, "body inside the crop in $inside of ${take.size} frames")
    }

    @Test
    fun stillSubjectGivesAStillCrop() {
        val keys = Reframer(spec()).solve(frames("clean"), Aspect.VERTICAL_9_16, 1920, 1080)
        val cx = keys.map { it.cx }
        assertTrue(cx.max() - cx.min() < 1e-3)
        assertTrue(keys.all { abs(it.rollDeg) < 0.6f })
    }

    @Test
    fun cropIsAtMostATwoTimesDigitalZoom() {
        // A small subject far away would want a tight crop; the crop stops at half the largest one.
        val small = frames("clean").map { f -> f.copy(pose = f.pose!!.map { it.copy(x = (it.x - 0.5f) * 0.2f + 0.5f, y = (it.y - 0.5f) * 0.2f + 0.5f) }) }
        val k = Reframer(spec()).solve(small, Aspect.LANDSCAPE_16_9, 1920, 1080).first()
        assertEquals(0.5f, k.h, 1e-4f)
        assertEquals(0.5f, k.w, 1e-4f)
    }

    @Test
    fun horizonIsCorrectedFromTheImu() {
        val take = frames("clean").map { it.copy(imu = it.imu.copy(rollDeg = 4f)) }
        val keys = Reframer(spec()).solve(take, Aspect.LANDSCAPE_16_9, 1920, 1080)
        assertTrue(keys.all { abs(it.rollDeg + 4f) < 1e-3 })
    }

    @Test
    fun framesWithoutASubjectHoldTheCrop() {
        val keys = Reframer(spec()).solve(frames("subject_lost"), Aspect.VERTICAL_9_16, 1920, 1080)
        val gone = keys.filter { it.tNanos in 3_100_000_000L..4_400_000_000L }.map { it.cx }
        assertTrue(gone.max() - gone.min() < 0.01)
    }
}
