package com.rehearsecam.voice

import com.rehearsecam.contracts.*
import org.junit.Assert.*
import org.junit.Test

class GestureHoldTest {
    @Test fun confirmsOnceAndRestartsAfterTrackingGap() {
        val hold = GestureHold()
        val hands = listOf(HandObs(emptyList(),true,Gesture.THUMB_UP,.9f))
        fun at(ms: Long) = hold.update(hands,ms*1_000_000)
        assertNull(at(0)); assertNull(at(300)); assertNull(at(600))
        assertEquals(Gesture.THUMB_UP,at(700)); assertNull(at(800))
        assertNull(at(1500)); assertNull(at(1850))
        assertEquals(Gesture.THUMB_UP,at(2200))
    }
}
