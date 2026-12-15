package com.rehearsecam.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.rehearsecam.contracts.*
import com.rehearsecam.contracts.SessionState.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SessionController @Inject constructor(private val engine: Engine) : ViewModel() {
    var state by mutableStateOf(IDLE)
        private set
    var profile by mutableStateOf(Profile.DANCE)
        private set
    var report by mutableStateOf<TakeReport?>(null)
        private set
    var decision by mutableStateOf<FrameDecision?>(null)
        private set
    private val frames = mutableListOf<FrameObs>()

    fun select(profile: Profile) { if (state == IDLE) this.profile = profile }

    fun configure(device: DeviceProfile) {
        engine.configure(ShotSpec(profile, emptyList(), emptyMap(), true), device, Lang.EN)
    }

    fun observe(frame: FrameObs) {
        decision = engine.onFrame(frame, state)
        if (state == REHEARSAL || state == CAPTURE) frames.add(frame)
    }

    fun advance() {
        state = when (state) {
            IDLE -> PREFLIGHT
            PREFLIGHT -> SETUP
            SETUP -> REHEARSAL
            REHEARSAL -> {
                engine.planFraming(frames, engine.calibrate(frames))
                if (engine.verify(frames).ok) ARMED else REHEARSAL
            }
            ARMED -> CAPTURE
            CAPTURE -> { report = engine.review(frames); REVIEW }
            REVIEW -> ARMED
        }
        frames.clear()
    }

    fun finish() {
        state = IDLE
        frames.clear()
        report = null
        decision = null
    }
}
