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
class SessionController @Inject constructor(private val engine: Engine, val archive: ArchiveQueue? = null) : ViewModel() {
    private var id = java.util.UUID.randomUUID().toString()
    private var recordingStart = 0L
    private var liveSupervision = true
    private val gaps = mutableListOf<Issue>()
    private var gapStart: Long? = null
    private var paused = false
    private fun takeTime() = (System.nanoTime()/1_000_000-recordingStart).coerceAtLeast(0)
    fun pressure(stop: Boolean) {
        paused = stop
        if (state != CAPTURE) return
        if (stop && gapStart == null) gapStart = takeTime()
        if (!stop) closeGap()
    }
    private fun closeGap() {
        gapStart?.let { gaps += Issue(it,takeTime(),"UNSUPERVISED_THERMAL",null,Priority.CRITICAL) }
        gapStart = null
    }
    var media: android.net.Uri? = null
        private set
    var state by mutableStateOf(IDLE)
        private set
    var profile by mutableStateOf(Profile.DANCE)
        private set
    var prompt by mutableStateOf("")
        private set
    var report by mutableStateOf<TakeReport?>(null)
        private set
    var decision by mutableStateOf<FrameDecision?>(null)
        private set
    var plan by mutableStateOf<FramingPlan?>(null)
        private set
    private val frames = mutableListOf<FrameObs>()

    fun select(profile: Profile) { if (state == IDLE) this.profile = profile }
    fun parse(text: String) = engine.parseCommand(text)

    fun configure(device: DeviceProfile) {
        val spec = ShotSpec(profile, emptyList(), emptyMap(), profile == Profile.DANCE, silentDuringTake = profile == Profile.DANCE)
        engine.configure(spec, device, Lang.EN)
        val sessionId = id
        archive?.submit { open(sessionId, spec, device) }
    }

    fun observe(frame: FrameObs) {
        val result = engine.onFrame(frame, state)
        decision = result
        result.utterances.firstOrNull()?.let { prompt = it.text }
        archive?.submit { frame(frame, result) }
        if (state == REHEARSAL || state == CAPTURE) frames.add(frame)
    }

    fun startTake(supervised: Boolean) {
        if (state != ARMED) return
        liveSupervision = supervised
        advance()
    }

    fun advance() {
        state = when (state) {
            IDLE -> PREFLIGHT
            PREFLIGHT -> SETUP
            SETUP -> { plan = null; REHEARSAL }
            REHEARSAL -> {
                val previous = plan
                val result = if (previous != null) engine.verify(frames) else null
                val next = result?.retryPlan ?: previous ?: engine.planFraming(frames, engine.calibrate(frames))
                val verified = result?.ok == true
                plan = next
                val envelope = decision?.envelope
                archive?.submit { plan(next, envelope, verified) }
                if (verified) ARMED else REHEARSAL
            }
            ARMED -> {
                recordingStart = System.nanoTime() / 1_000_000
                gaps.clear(); gapStart = if (paused) 0L else null
                archive?.submit { beginTake() }
                CAPTURE
            }
            CAPTURE -> {
                closeGap()
                val reviewed = engine.review(frames)
                if (!liveSupervision) gaps.add(Issue(0,takeTime(),"UNSUPERVISED_CAMERA",null,Priority.INFO))
                report = if (gaps.isEmpty()) reviewed else reviewed.copy(
                    scores = if (frames.isEmpty()) emptyMap() else reviewed.scores,
                    issues = (reviewed.issues+gaps).sortedBy { it.startMs }, outMs = maxOf(reviewed.outMs,takeTime()),
                    presetPassed = null, recommendation = "Review the unsupervised interval before using this take.")
                REVIEW
            }
            REVIEW -> ARMED
        }
        frames.clear()
    }

    fun recorded(uri: android.net.Uri) {
        if (state != CAPTURE) return
        media = uri
        advance()
        val result = report ?: return
        val duration = System.nanoTime() / 1_000_000 - recordingStart
        archive?.submit { endTake(uri, result, duration) }
    }

    override fun onCleared() { archive?.close() }

    fun finish() {
        archive?.submit { finish() }
        id = java.util.UUID.randomUUID().toString()
        media = null
        plan = null
        state = IDLE
        frames.clear()
        report = null
        decision = null
        prompt = ""
    }
}
