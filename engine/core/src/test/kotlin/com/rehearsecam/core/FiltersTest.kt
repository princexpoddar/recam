package com.rehearsecam.core

import com.rehearsecam.contracts.Lm
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FiltersTest {
    private val fps = 15.0

    private fun std(v: List<Double>): Double {
        val m = v.average()
        return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
    }

    @Test
    fun oneEuroRemovesJitterAtRest() {
        val rnd = Random(7)
        val f = OneEuroFilter()
        val raw = List(300) { 0.5 + rnd.nextGaussian() * 0.005 }
        val out = raw.mapIndexed { i, v -> f.filter(v, i / fps) }
        val tail = 30
        assertTrue(std(out.drop(tail)) < 0.5 * std(raw.drop(tail)), "jitter at least halved")
        assertEquals(0.5, out.drop(tail).average(), 0.002)
    }

    @Test
    fun oneEuroLagsLessOnFastMotionThanAPlainLowPass() {
        // A fast sweep: 1.5 frame-widths per second (an arm swing).
        val adaptive = OneEuroFilter(minCutoff = 1.0, beta = 2.0)
        val plain = OneEuroFilter(minCutoff = 1.0, beta = 0.0)
        var errAdaptive = 0.0
        var errPlain = 0.0
        for (i in 0 until 15) {
            val t = i / fps
            val v = 1.5 * t
            errAdaptive = abs(adaptive.filter(v, t) - v)
            errPlain = abs(plain.filter(v, t) - v)
        }
        assertTrue(errAdaptive < 0.5 * errPlain, "adaptive lag $errAdaptive vs plain $errPlain")
        assertTrue(errAdaptive < 0.08)
    }

    @Test
    fun oneEuroPassesFirstSampleAndIgnoresNonIncreasingTime() {
        val f = OneEuroFilter()
        assertFalse(f.initialized)
        assertEquals(0.3, f.filter(0.3, 1.0))
        assertTrue(f.initialized)
        val a = f.filter(0.6, 1.1)
        assertEquals(a, f.filter(0.9, 1.1))
        f.reset()
        assertEquals(0.9, f.filter(0.9, 2.0))
    }

    @Test
    fun landmarkSmootherResetsAfterAGapOrALostSubject() {
        val s = LandmarkSmoother(size = 2, maxGapSeconds = 0.5)
        val a = listOf(Lm(0.1f, 0.1f, visibility = 0.9f), Lm(0.2f, 0.2f, visibility = 0.3f))
        val b = listOf(Lm(0.8f, 0.8f, visibility = 0.9f), Lm(0.9f, 0.9f, visibility = 0.3f))
        s.smooth(a, 0.0)
        val smoothed = s.smooth(b, 1 / fps)!!
        assertTrue(smoothed[0].x < 0.8f, "glides toward a nearby update")
        assertEquals(0.3f, smoothed[1].visibility, "visibility passes through")
        // After a 1 s gap the new position is taken as is.
        assertEquals(0.8f, s.smooth(b, 1.2)!![0].x)
        // A lost subject resets too.
        assertNull(s.smooth(null, 1.3))
        assertEquals(0.1f, s.smooth(a, 1.4)!![0].x)
    }

    @Test
    fun hysteresisNeedsThreeLowFramesToGoOutAndOneHighFrameToComeIn() {
        val h = VisibilityHysteresis(size = 1)
        fun step(v: Float) = h.update(listOf(Lm(0.5f, 0.5f, visibility = v)))[0]
        assertFalse(h.isIn(0), "starts out")
        assertFalse(step(0.5f), "between thresholds keeps out")
        assertTrue(step(0.65f), "above 0.6 comes in at once")
        assertTrue(step(0.3f)); assertTrue(step(0.3f))
        assertFalse(step(0.3f), "third consecutive low frame goes out")
        assertTrue(step(0.7f))
        // A middle value breaks the run of low frames.
        assertTrue(step(0.3f)); assertTrue(step(0.3f)); assertTrue(step(0.5f))
        assertTrue(step(0.3f)); assertTrue(step(0.3f))
        assertFalse(step(0.3f))
        // Exactly at the thresholds is neither in nor out.
        assertFalse(step(0.6f))
        assertTrue(step(0.61f))
        assertTrue(step(0.4f)); assertTrue(step(0.4f)); assertTrue(step(0.4f))
    }

    @Test
    fun hysteresisTreatsAMissingPoseAsInvisible() {
        val h = VisibilityHysteresis(size = 3)
        val seen = List(3) { Lm(0.5f, 0.5f, visibility = 0.9f) }
        assertContentEquals(booleanArrayOf(true, true, true), h.update(seen))
        h.update(null); h.update(null)
        assertContentEquals(booleanArrayOf(true, true, true), h.states())
        assertContentEquals(booleanArrayOf(false, false, false), h.update(null))
        h.reset()
        assertContentEquals(booleanArrayOf(false, false, false), h.states())
    }

    @Test
    fun persistenceFiresAfterTheConditionHoldsLongEnough() {
        val p = Persistence.ms(300)
        val frame = 66_666_667L
        assertFalse(p.update(true, 0))
        assertFalse(p.update(true, 4 * frame)) // 267 ms
        assertTrue(p.update(true, 5 * frame))  // 333 ms
        assertEquals(5 * frame, p.heldNanos(5 * frame))
        assertFalse(p.update(false, 6 * frame), "a false sample restarts the clock")
        assertEquals(0L, p.heldNanos(6 * frame))
        assertFalse(p.update(true, 7 * frame))
        assertTrue(p.update(true, 12 * frame))
    }
}
