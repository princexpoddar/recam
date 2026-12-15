package com.rehearsecam.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import com.rehearsecam.contracts.*
import com.rehearsecam.contracts.SessionState.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SessionController @Inject constructor(private val engine: Engine, val archive: ArchiveQueue? = null) : ViewModel() {
    private var id = java.util.UUID.randomUUID().toString()
    private var recordingStart = 0L
    private var captureStartedNs = 0L
    var recordedMs by mutableLongStateOf(0)
        private set
    fun videoProgress(ms: Long, bytes: Long) {
        if (state == CAPTURE && bytes > 0) recordedMs = ms
    }
    fun failedRecording(message: String) {
        if (state != CAPTURE) return
        archive?.submit { discardUnfinishedTake() }
        frames.clear()
        recordedMs = 0
        state = ARMED
        prompt = message
    }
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

    var language by mutableStateOf(Lang.EN)
    var script by mutableStateOf("")
    var spec by mutableStateOf(defaultSpec(profile))
        private set
    private var device: DeviceProfile? = null
    private var reviewedFrames: List<FrameObs> = emptyList()
    var regionToMark by mutableStateOf<String?>(null)
        private set
    fun askForRegion(label: String) {
        if (state == SETUP) regionToMark = label
    }
    fun markRegion(box: NormRect) {
        val label = regionToMark ?: return
        if (state == SETUP) changeSpec(spec.copy(keepClear=spec.keepClear + (label to box)))
        regionToMark = null
    }
    fun cancelRegion() { regionToMark = null }
    private var decisionPromptCode: String? = null
    var latest: FrameObs? = null
        private set
    fun crops(aspect: Aspect, width: Int, height: Int) = engine.solveReframe(reviewedFrames, aspect, width, height)
    private fun defaultSpec(p: Profile) = ShotSpec(p, emptyList(), emptyMap(), p == Profile.DANCE,
        silentDuringTake = p == Profile.DANCE, levelMode = LevelMode.RELAXED)
    fun changeSpec(value: ShotSpec) {
        if (state !in listOf(IDLE, PREFLIGHT, SETUP)) return
        spec = value.copy(levelMode = spec.levelMode)
        profile = value.profile
        device?.let { configure(it, true) }
    }

    fun setLevelMode(mode: LevelMode) {
        if (mode == spec.levelMode || state !in listOf(IDLE, PREFLIGHT, SETUP)) return
        spec = spec.copy(levelMode = mode)
        prompt = ""
        device?.let { configure(it, true) }
    }

    fun select(profile: Profile) { if (state == IDLE) changeSpec(defaultSpec(profile)) }
    fun parse(text: String) = engine.parseCommand(text)

    fun configure(device: DeviceProfile, force: Boolean = false) {
        if (!force && this.device == device) return
        this.device = device
        engine.configure(spec, device, language)
        val sessionId = id
        val configuredSpec = spec
        archive?.submit { open(sessionId, configuredSpec, device) }
    }

    fun observe(frame: FrameObs) {
        if (device == null) return
        latest = frame
        val result = engine.onFrame(frame, state)
        decision = result
        if (decisionPromptCode == "TILT" && result.findings.none { it.code == "TILT" }) prompt = ""
        result.utterances.firstOrNull()?.let { prompt = it.text; decisionPromptCode = it.findingCode }
        val captureNs = if (state == CAPTURE) (System.nanoTime() - captureStartedNs).coerceAtLeast(0L) else null
        archive?.submit { frame(frame, result, captureNs) }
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
            SETUP -> { plan = null; regionToMark = null; REHEARSAL }
            REHEARSAL -> {
                val previous = plan
                if (previous != null && !hasVerificationWindow(frames)) {
                    prompt = "Repeat your widest movement in view for three continuous seconds."
                    return
                }
                val result = if (previous != null) engine.verify(frames) else null
                val next = result?.retryPlan ?: previous ?: engine.planFraming(frames, engine.calibrate(frames))
                val verified = result?.ok == true
                plan = next
                val envelope = decision?.envelope
                archive?.submit { plan(next, envelope, verified) }
                if (verified) ARMED else REHEARSAL
            }
            ARMED -> {
                prompt = ""
                recordedMs = 0
                captureStartedNs = System.nanoTime()
                recordingStart = captureStartedNs / 1_000_000
                gaps.clear(); gapStart = if (paused) 0L else null
                archive?.submit { beginTake() }
                CAPTURE
            }
            CAPTURE -> {
                prompt = ""
                closeGap()
                reviewedFrames = frames.toList()
                val reviewed = engine.review(reviewedFrames)
                if (!liveSupervision) gaps.add(Issue(0,takeTime(),"UNSUPERVISED_CAMERA",null,Priority.INFO))
                report = if (gaps.isEmpty()) reviewed else reviewed.copy(
                    scores = if (frames.isEmpty()) emptyMap() else reviewed.scores,
                    issues = (reviewed.issues+gaps).sortedBy { it.startMs }, outMs = maxOf(reviewed.outMs,takeTime()),
                    presetPassed = null, recommendation = "Review the unsupervised interval before using this take.")
                REVIEW
            }
            REVIEW -> {
                plan = null
                prompt = ""
                audioSummary = ""
                device?.let { configure(it, true) }
                SETUP
            }
        }
        frames.clear()
    }

    var audioSummary by mutableStateOf("")
        private set

    fun recorded(uri: android.net.Uri, sound: suspend () -> java.util.NavigableMap<Long, AudioObs>) {
        if (state != CAPTURE) return
        media = uri
        advance()
        val result = report ?: return
        val duration = System.nanoTime() / 1_000_000 - recordingStart
        archive?.submit { endTake(uri, result, duration) }
        val sessionId = id
        val captured = reviewedFrames
        audioSummary = "Checking recorded audio…"
        viewModelScope.launch {
            try {
                val windows = sound()
                if (media != uri || state != REVIEW || id != sessionId) return@launch
                audioSummary = if (windows.isEmpty()) "No audio track" else {
                    val loudest = windows.values.maxOf { it.rmsDb }
                    val clipped = windows.values.maxOf { it.clippedFraction }
                    "Recorded audio · peak window ${loudest.toInt()} dBFS · worst clipping ${"%.1f".format(clipped*100)}%"
                }
                if (windows.isEmpty() || captured.isEmpty()) return@launch
                val origin = captured.first().tNanos
                val enriched = captured.map { f ->
                    val ms = (f.tNanos-origin)/1_000_000
                    f.copy(audio = windows.floorEntry(ms)?.value ?: windows.firstEntry()?.value)
                }
                reviewedFrames = enriched
                val updated = engine.review(enriched)
                val revised = if (gaps.isEmpty()) updated else updated.copy(issues = (updated.issues+gaps).sortedBy { it.startMs },
                    recommendation=result.recommendation,outMs=result.outMs,presetPassed=null)
                report = revised
                archive?.submit { reviseAudio(sessionId,uri,enriched,revised) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { if (media == uri) audioSummary = "Recorded audio analysis unavailable" }
        }
    }

    override fun onCleared() { archive?.close() }

    fun finish() {
        archive?.submit { finish() }
        id = java.util.UUID.randomUUID().toString()
        reviewedFrames = emptyList()
        latest = null
        regionToMark = null
        device = null
        media = null
        plan = null
        state = IDLE
        frames.clear()
        report = null
        decision = null
        prompt = ""
    }
}
