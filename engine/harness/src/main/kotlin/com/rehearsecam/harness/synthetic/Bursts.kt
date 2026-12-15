package com.rehearsecam.harness.synthetic

import com.rehearsecam.contracts.BurstFrame
import com.rehearsecam.contracts.FrameObs

/**
 * A six-frame burst for the burst ranker (B10), taken from synthetic scenarios with one flaw each:
 *  0 eyes closed · 1 motion blur · 2 the good one · 3 hand cut off by the frame edge · 4 underexposed face ·
 *  5 good but a little softer than 2.
 * The expected top three are 2, 5, 3.
 */
object Bursts {
    fun portrait(gen: SyntheticGenerator = SyntheticGenerator()): List<BurstFrame> {
        val clean = gen.generate(Scenarios.byName("clean")!!).frames
        val handOut = gen.generate(Scenarios.byName("hand_out")!!).frames
        fun base(i: Int): FrameObs = clean[30 + i].copy(sharpness = 150f)
        val frames = listOf(
            base(0).let { it.copy(face = it.face!!.copy(leftEyeOpen = 0.08f, rightEyeOpen = 0.10f)) },
            base(1).copy(sharpness = 40f),
            base(2),
            handOut[60].copy(sharpness = 150f), // 4.0 s: left hand out through the right edge
            base(4).let { it.copy(luma = it.luma.copy(face = 0.18f, global = 0.20f)) },
            base(5).copy(sharpness = 135f),
        )
        return frames.mapIndexed { i, f -> BurstFrame(i, f) }
    }
}
