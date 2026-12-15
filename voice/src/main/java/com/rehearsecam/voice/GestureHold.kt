package com.rehearsecam.voice

import com.rehearsecam.contracts.Gesture
import com.rehearsecam.contracts.HandObs

class GestureHold {
    private var gesture = Gesture.NONE
    private var since = 0L
    private var last = 0L
    private var fired = false
    fun update(hands: List<HandObs>, timeNs: Long): Gesture? {
        val seen = hands.filter { it.gesture != Gesture.NONE && it.gestureScore >= .65f }
            .maxByOrNull { it.gestureScore }?.gesture ?: Gesture.NONE
        if (seen != gesture || timeNs-last !in 0..400_000_000L) {
            since = timeNs; gesture = seen; fired = false
        }
        last = timeNs
        if (seen == Gesture.NONE || fired || timeNs-since < 700_000_000L) return null
        fired = true
        return seen
    }
}
