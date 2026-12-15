package com.rehearsecam.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** How a distance is spoken (report §5.3: "half a step", "one step", or metres). */
enum class StepKind { NONE, HALF_STEP, ONE_STEP, TWO_STEPS, METRES }

/** A rounded spoken distance. [metres] is the value to speak for [StepKind.METRES], else the nominal length. */
data class SpokenDistance(val kind: StepKind, val metres: Double)

object Units {
    /** Length of one ordinary step, in metres. */
    const val STEP_M = 0.6

    /** Distances under this are not worth an instruction. */
    const val NEGLIGIBLE_M = 0.15

    /**
     * Rounds a distance (sign ignored) to what people can act on:
     * < 0.15 m nothing; < 0.45 m half a step; < 0.9 m one step; < 1.5 m two steps;
     * otherwise metres rounded to the nearest 0.5. A ±20 % distance estimate is enough at this resolution.
     */
    fun spokenDistance(metres: Double): SpokenDistance {
        val d = abs(metres)
        return when {
            d < NEGLIGIBLE_M -> SpokenDistance(StepKind.NONE, 0.0)
            d < 0.45 -> SpokenDistance(StepKind.HALF_STEP, STEP_M / 2)
            d < 0.9 -> SpokenDistance(StepKind.ONE_STEP, STEP_M)
            d < 1.5 -> SpokenDistance(StepKind.TWO_STEPS, 2 * STEP_M)
            else -> SpokenDistance(StepKind.METRES, (d * 2).roundToInt() / 2.0)
        }
    }

    /** Tilt in whole degrees for speech ("The phone is tilted 3 degrees"); sign ignored. */
    fun spokenDegrees(deg: Double): Int = abs(deg).roundToInt()
}
