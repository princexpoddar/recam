package com.rehearsecam.app

import com.rehearsecam.contracts.SessionState.*
import org.junit.Assert.*
import org.junit.Test

class RecordingGuidanceTest {
    @Test fun videoGuidanceStopsAtCountdownAndStaysOffUntilFinalized() {
        assertFalse(guidanceBlocked(SETUP, isPhoto = false, busy = false))
        assertFalse(guidanceBlocked(REHEARSAL, isPhoto = false, busy = false))
        assertFalse(guidanceBlocked(ARMED, isPhoto = false, busy = false))
        assertTrue(guidanceBlocked(ARMED, isPhoto = false, busy = true))
        assertTrue(guidanceBlocked(CAPTURE, isPhoto = false, busy = false))
        assertTrue(guidanceBlocked(CAPTURE, isPhoto = false, busy = true))
        assertFalse(guidanceBlocked(REVIEW, isPhoto = false, busy = false))
        assertFalse(guidanceBlocked(SETUP, isPhoto = false, busy = false))
    }

    @Test fun photoCountdownCanStillUseSpokenGuidance() {
        assertFalse(guidanceBlocked(ARMED, isPhoto = true, busy = true))
    }
}
