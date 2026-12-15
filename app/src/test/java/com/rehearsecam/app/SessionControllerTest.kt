package com.rehearsecam.app

import com.rehearsecam.contracts.SessionState.*
import org.junit.Assert.*
import org.junit.Test

class SessionControllerTest {
    @Test fun limitedCameraKeepsAnUnsupervisedTakeReviewable() {
        val session = SessionController(FakeEngine())
        repeat(5) { session.advance() }
        assertEquals(ARMED, session.state)
        session.startTake(false)
        session.advance()
        val report = requireNotNull(session.report)
        assertEquals("UNSUPERVISED_CAMERA", report.issues.single().code)
        assertNull(report.presetPassed)
    }

    @Test fun fullSessionAndSecondTake() {
        val session = SessionController(FakeEngine())
        for (expected in listOf(PREFLIGHT, SETUP, REHEARSAL, REHEARSAL, ARMED, CAPTURE, REVIEW, ARMED, CAPTURE, REVIEW)) {
            session.advance()
            assertEquals(expected, session.state)
        }
        assertNotNull(session.report)
        session.finish()
        assertEquals(IDLE, session.state)
        assertNull(session.report)
    }
}
