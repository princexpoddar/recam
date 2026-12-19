package com.rehearsecam.app

import com.rehearsecam.contracts.*
import com.rehearsecam.app.CaptureCues.Signal.*
import org.junit.Assert.*
import org.junit.Test

class CaptureCuesTest {
    private val cues = CaptureCues()
    private fun frame(t: Int, sign: Gesture = Gesture.OPEN_PALM, left: Boolean = true,
                      score: Float = .95f, fresh: Boolean = true) =
        FrameObs(t*100_000_000L, 1f, false, null, null, listOf(HandObs(emptyList(),left,sign,score)),
            null, LumaStats(.5f,null,.5f,null,null,0f,0f), ChromaStats(null,null), 10f, ImuObs(0f,0f,0f,false), null,
            freshHands=fresh)
    private fun watch(frame: FrameObs, stop: VideoStop = VideoStop.PALM) =
        cues.update(SessionState.CAPTURE, null, stop, frame, false)

    @Test fun evenLongPalmsAreIgnoredOnDefaultAndTimedTakes() {
        for (mode in listOf(VideoStop.MANUAL,VideoStop.TIMED)) {
            repeat(50) { assertEquals(NONE,watch(frame(it),mode)) }
            assertEquals(0,cues.palmSeconds)
        }
    }

    @Test fun visibleCountdownCanBeCancelledByLoweringHand() {
        repeat(15) { assertEquals(NONE,watch(frame(it))) }
        assertEquals(2,cues.palmSeconds)
        assertEquals(NONE,watch(frame(15,Gesture.NONE)))
        assertEquals(0,cues.palmSeconds)
        for (i in 16..45) assertEquals(NONE,watch(frame(i)))
        assertEquals(STOP,watch(frame(46)))
        assertEquals(NONE,watch(frame(47)))
    }

    @Test fun trackingGapsHandSwapsAndCachedDetectionsCannotFinishAHold() {
        for (invalid in listOf(frame(30,left=false),frame(30,score=.65f),frame(35),frame(30,fresh=false))) {
            cues.reset()
            repeat(30) { assertEquals(NONE,watch(frame(it))) }
            assertEquals(NONE,watch(invalid))
        }
        repeat(50) { assertEquals(NONE,watch(frame(36+it,fresh=false))) }
        assertEquals(0,cues.palmSeconds)
    }

    @Test fun startsOnlyAfterExplicitArmingAndStableFraming() {
        fun read(t: Int, framed: Boolean, stage: SessionState = SessionState.ARMED) =
            cues.update(stage,VideoStart.FRAMED,VideoStop.MANUAL,frame(t),framed)
        repeat(12) { assertEquals(NONE,read(it,true,SessionState.SETUP)) }
        for (i in 12..24) assertEquals(NONE,read(i,i != 18))
        assertEquals(START,read(26,true))
    }

    @Test fun thumbHoldSurvivesSparseFreshObservations() {
        fun read(t: Int) = cues.update(SessionState.ARMED, VideoStart.THUMB, VideoStop.PALM,
            frame(t, Gesture.THUMB_UP), false)
        assertEquals(NONE, read(0))
        assertEquals(NONE, read(5))
        assertEquals(START, read(10))
    }

    @Test fun realThumbConfidenceTraceStartsOnceAfterAHold() {
        // Scores from the bundled gesture.task on MediaPipe's thumb_up.jpg at 5 Hz.
        val scores = listOf(.744f, .696f, .688f, .688f, .687f, .687f)
        val signals = scores.mapIndexed { index, score ->
            cues.update(SessionState.ARMED, VideoStart.THUMB, VideoStop.PALM,
                frame(index * 2, Gesture.THUMB_UP, score = score), false)
        }
        assertEquals(listOf(NONE, NONE, NONE, NONE, START, NONE), signals)
        cues.reset()
        for (i in 0..10) assertEquals(NONE, cues.update(SessionState.ARMED, VideoStart.THUMB, VideoStop.PALM,
            frame(i * 2, Gesture.THUMB_UP, score = .6f), false))
    }

    @Test fun thumbMustMatchTheSelectedStart() {
        fun read(t: Int, waiting: VideoStart?) =
            cues.update(SessionState.ARMED,waiting,VideoStop.MANUAL,frame(t,Gesture.THUMB_UP),false)
        repeat(15) { assertEquals(NONE,read(it,null)) }
        for (i in 15..21) assertEquals(NONE,read(i,VideoStart.THUMB))
        assertEquals(START,read(22,VideoStart.THUMB))
    }
}
