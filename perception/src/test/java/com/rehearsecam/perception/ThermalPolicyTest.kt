package com.rehearsecam.perception

import org.junit.Assert.assertEquals
import org.junit.Test

class ThermalPolicyTest {
    @Test fun pressureReducesOnlyAnalysis() {
        assertEquals(listOf(30,30,10,6,0,0,0),(0..6).map { ThermalPolicy.fromStatus(it).maxHz })
        assertEquals(listOf(false,false,false,true,true,true,true),(0..6).map { ThermalPolicy.fromStatus(it).poseOnly })
    }
}
