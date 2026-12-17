package com.rehearsecam.app

import com.rehearsecam.contracts.*

/** Only new observations may advance a hold. No timer can complete a gesture after tracking is lost. */
internal class CaptureCues {
    enum class Signal { NONE, START, STOP }
    private enum class Watch { FRAME, THUMB, PALM }

    private var watch: Watch? = null
    private var left: Boolean? = null
    private var since = 0L
    private var last = 0L
    private var fired = false
    var palmSeconds = 0
        private set

    fun reset() {
        watch = null
        left = null
        fired = false
        palmSeconds = 0
    }

    fun update(stage: SessionState, waiting: VideoStart?, stop: VideoStop, frame: FrameObs, framed: Boolean): Signal {
        val mode = when {
            stage == SessionState.ARMED && waiting == VideoStart.FRAMED -> Watch.FRAME
            stage == SessionState.ARMED && waiting == VideoStart.THUMB -> Watch.THUMB
            stage == SessionState.CAPTURE && stop == VideoStop.PALM -> Watch.PALM
            else -> { reset(); return Signal.NONE }
        }
        val now = frame.tNanos
        if (watch != mode || now - last !in 0..400_000_000L) reset()
        if (mode != Watch.FRAME && !frame.freshHands) return Signal.NONE
        val target = if (mode == Watch.PALM) Gesture.OPEN_PALM else Gesture.THUMB_UP
        val hand = if (mode == Watch.FRAME) null else frame.hands.firstOrNull {
            it.gesture == target && it.gestureScore >= .8f && (left == null || left == it.isLeft)
        }
        if (if (mode == Watch.FRAME) !framed else hand == null) {
            reset()
            return Signal.NONE
        }
        if (fired) return Signal.NONE
        if (watch == null) {
            watch = mode
            left = hand?.isLeft
            since = now
        }
        last = now
        val elapsed = now - since
        if (mode == Watch.PALM && elapsed >= 500_000_000L) palmSeconds = 3 - (elapsed / 1_000_000_000L).toInt()
        if (elapsed < if (mode == Watch.PALM) 3_000_000_000L else 700_000_000L) return Signal.NONE
        fired = true
        return if (mode == Watch.PALM) Signal.STOP else Signal.START
    }
}
