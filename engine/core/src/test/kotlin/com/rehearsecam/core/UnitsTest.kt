package com.rehearsecam.core

import kotlin.test.Test
import kotlin.test.assertEquals

class UnitsTest {
    @Test
    fun distancesRoundToStepsThenHalfMetres() {
        val cases = listOf(
            0.0 to StepKind.NONE, 0.14 to StepKind.NONE,
            0.15 to StepKind.HALF_STEP, 0.44 to StepKind.HALF_STEP,
            0.45 to StepKind.ONE_STEP, 0.89 to StepKind.ONE_STEP,
            0.9 to StepKind.TWO_STEPS, 1.49 to StepKind.TWO_STEPS,
            1.5 to StepKind.METRES, 4.0 to StepKind.METRES,
        )
        for ((m, kind) in cases) {
            assertEquals(kind, Units.spokenDistance(m).kind, "$m m")
            assertEquals(kind, Units.spokenDistance(-m).kind, "sign ignored for $m m")
        }
    }

    @Test
    fun metresRoundToTheNearestHalf() {
        assertEquals(1.5, Units.spokenDistance(1.6).metres)
        assertEquals(2.0, Units.spokenDistance(1.8).metres)
        assertEquals(2.5, Units.spokenDistance(2.6).metres)
        assertEquals(Units.STEP_M, Units.spokenDistance(0.7).metres)
        assertEquals(Units.STEP_M / 2, Units.spokenDistance(0.3).metres)
    }

    @Test
    fun degreesAreWholeAndUnsigned() {
        assertEquals(3, Units.spokenDegrees(2.6))
        assertEquals(3, Units.spokenDegrees(-3.2))
        assertEquals(0, Units.spokenDegrees(0.4))
    }
}
