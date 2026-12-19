package com.rehearsecam.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import com.rehearsecam.contracts.*
import com.rehearsecam.director.PlanQuestion
import com.rehearsecam.contracts.SessionState.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SessionController @Inject constructor(private val engine: Engine, val archive: ArchiveQueue? = null) : ViewModel() {
    private var id = java.util.UUID.randomUUID().toString()
    private var recordingStart = 0L
    private var captureStartedNs = 0L
    private var firstCaptureSensorNs: Long? = null
    private var firstCaptureOffsetNs = 0L
    private var openedAtNs = System.nanoTime()
    var setupMs = 0L
        private set
    var recordedMs by mutableLongStateOf(0)
        private set
    var voicedMs by mutableLongStateOf(0)
        private set
    var audioWarning by mutableStateOf("")
        private set
    private var silentMs = 0L
    private var loudMs = 0L
    fun videoProgress(ms: Long, bytes: Long, amplitude: Double? = null) {
        if (state != CAPTURE || bytes == 0L) return
        val interval = (ms-recordedMs).coerceIn(0,500)
        recordedMs = ms
        if (amplitude == null) {
            audioWarning = ""
            silentMs = 0
            loudMs = 0
            return
        }
        if (amplitude > .012) voicedMs += interval
        silentMs = if (amplitude < .0032) silentMs + interval else 0
        loudMs = if (amplitude >= .99) loudMs + interval else 0
        audioWarning = when {
            loudMs >= 300 -> "Microphone level is too high"
            silentMs >= 3000 && profile in listOf(Profile.TALK,Profile.COOKING) -> "Microphone is quiet. Move closer to the speaker."
            else -> ""
        }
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
    /** Rehearsal checks that failed in a row. After [RECORD_ANYWAY_AFTER] the user may record without a verified plan. */
    var failedChecks by mutableIntStateOf(0)
        private set
    /** The current take was armed with "Record anyway", so its framing was never verified. */
    var unverifiedTake = false
        private set
    val canRecordAnyway get() = state == REHEARSAL && failedChecks >= RECORD_ANYWAY_AFTER
    /** Arms a take after repeated failed checks. Live guidance and the review still flag every moment out of frame. */
    fun recordAnyway(): Boolean {
        if (!canRecordAnyway) return false
        unverifiedTake = true
        failedChecks = 0
        frames.clear()
        state = ARMED
        prompt = "Framing not verified. Solake still watches the take and flags any moment you leave the frame."
        return true
    }
    private fun withUnverifiedNote(report: TakeReport, unverified: Boolean) = if (!unverified) report else
        report.copy(issues = (listOf(Issue(0,report.outMs,"UNVERIFIED_FRAMING",null,Priority.INFO)) + report.issues).sortedBy { it.startMs })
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
    /** True while a photo has nobody in frame: the shot is the scene, so person coaching stays quiet. */
    var sceneOnly by mutableStateOf(false)
        private set
    private var personSeenNs = 0L
    /** The user picked the Scene mode: no person coaching at all, not only once nobody is seen. */
    var sceneMode by mutableStateOf(false)
    private var sceneSteadyNs = 0L
    var plan by mutableStateOf<FramingPlan?>(null)
        private set
    private val frames = mutableListOf<FrameObs>()

    var language by mutableStateOf(Lang.EN)
    var script by mutableStateOf("")
    var spec by mutableStateOf(defaultSpec(profile))
        private set
    private var device: DeviceProfile? = null
    var reference by mutableStateOf<com.rehearsecam.perception.ShotReference?>(null)
    var referenceRegion by mutableStateOf<NormRect?>(null)
    var dualPreview by mutableStateOf(false)
    internal val showFormatPreviews get() = dualPreview && state in listOf(SETUP, REHEARSAL, ARMED, CAPTURE)
    var moveCheck by mutableStateOf("")
    var checkingMovement by mutableStateOf(false)
    internal var reviewedSpec = spec
        private set
    internal val savedVersions = androidx.compose.runtime.mutableStateMapOf<Version, SavedVersion>()
    internal val versionErrors = androidx.compose.runtime.mutableStateMapOf<Version, String>()
    internal var exportingVersion by mutableStateOf<Version?>(null)
        private set
    /** The filter applied to every exported version of this take. */
    internal var versionLook by mutableStateOf("Original")
        private set
    internal fun chooseVersionLook(name: String) {
        if (name == versionLook || exportJob?.isActive == true) return
        versionLook = name
        savedVersions.clear()
        versionErrors.clear()
    }
    private var exportJob: kotlinx.coroutines.Job? = null
    private var reviewAudio: java.util.NavigableMap<Long, AudioObs>? = null
    private fun clearExports() {
        exportJob?.cancel()
        exportJob = null
        exportingVersion = null
        versionLook = "Original"
        savedVersions.clear()
        versionErrors.clear()
        scannedMedia = null
        scannedFrames = emptyList()
        reviewAudio = null
    }

    internal fun saveVersions(context: android.content.Context, uri: android.net.Uri, report: TakeReport, versions: List<Version>) {
        if (media != uri || exportJob?.isActive == true) return
        exportJob = viewModelScope.launch {
            try {
                for (version in versions.filterNot(savedVersions::containsKey)) {
                    exportingVersion = version
                    versionErrors.remove(version)
                    try { savedVersions[version] = makeVersion(context.applicationContext, this@SessionController, uri, report, version) }
                    catch (c: kotlinx.coroutines.CancellationException) { throw c }
                    catch (e: Exception) {
                        android.util.Log.w("SessionController", "Couldn't save $version", e)
                        versionErrors[version] = e.message ?: "Could not save this version."
                    }
                }
            } finally { if (media == uri) exportingVersion = null }
        }
    }

    private var scannedMedia: android.net.Uri? = null
    private var scannedFrames = emptyList<FrameObs>()

    internal suspend fun editFrames(context: android.content.Context, uri: android.net.Uri): Pair<List<FrameObs>, Long> {
        if (reviewedFrames.any { it.pose != null || it.hands.isNotEmpty() || it.face != null || it.objectBox != null })
            return reviewedFrames to firstCaptureOffsetNs
        if (scannedMedia != uri) {
            val decoded = com.rehearsecam.perception.scanRecordedSubjects(context, uri, reviewedSpec.objectRegion)
            val sound = reviewAudio
            scannedFrames = if (sound == null) decoded else decoded.map { it.copy(audio = sound.floorEntry(it.tNanos / 1_000_000)?.value) }
            scannedMedia = uri
        }
        return scannedFrames to (scannedFrames.firstOrNull()?.tNanos ?: 0L)
    }

    private var reviewedFrames: List<FrameObs> = emptyList()
    var regionToMark by mutableStateOf<String?>(null)
        private set
    var plannerOpen by mutableStateOf(false)
        private set
    var questions by mutableStateOf(emptyList<PlanQuestion>())
        private set
    fun planQuestions(next: List<PlanQuestion>) {
        revision++
        questions = next
        if (next.isNotEmpty()) plannerOpen = true
    }
    fun showPlanner(open: Boolean) {
        if (open == plannerOpen) return
        plannerOpen = open
        planQuestions(emptyList())
    }
    var conversation by mutableStateOf(emptyList<Pair<String,String>>())
        private set
    var canUndo by mutableStateOf(false)
        private set
    var revision by mutableLongStateOf(0)
        private set
    private var previousSpec: ShotSpec? = null
    fun reply(text: String, response: String) {
        conversation = (conversation + (text to response)).takeLast(6)
    }
    fun undoEdit() {
        val previous = previousSpec ?: return
        changeSpec(previous)
        previousSpec = null
        canUndo = false
        regionToMark = null
        reply("Undo", com.rehearsecam.director.ShotPlanner.describe(spec))
    }
    fun openCamera() { if (state == IDLE) state = SETUP }
    /** Starting fresh from Settings keeps the bound camera and its capabilities. */
    fun restartCamera(boundDevice: DeviceProfile?) {
        finish()
        openCamera()
        boundDevice?.let { configure(it) }
    }

    fun resetPlan() {
        val medium = spec.medium
        changeSpec(defaultSpec(profile).copy(medium=medium))
        reply("Reset",com.rehearsecam.director.ShotPlanner.describe(spec))
    }
    fun checks() { if (state == SETUP) { showPlanner(false); state = PREFLIGHT } }
    fun armDirect(): Boolean {
        showPlanner(false)
        if (state !in listOf(SETUP, REHEARSAL)) return state == ARMED
        startArchive()
        regionToMark = null
        plan = null
        prompt = ""
        frames.clear()
        state = ARMED
        return true
    }
    fun disarm() {
        if (state != ARMED) return
        state = SETUP
        prompt = ""
        plan = null
        unverifiedTake = false
        device?.let { configure(it, true) }
    }
    fun askForRegion(label: String) {
        if (state == SETUP) regionToMark = label
    }
    fun markRegion(box: NormRect) {
        val label = regionToMark ?: return
        if (label == "reference subject" && state == SETUP) { referenceRegion = box; regionToMark = null; return }
        if (state == SETUP) changeSpec(if ((label == "product" && spec.tracksObject || label == "table detail" && profile == Profile.COOKING)) spec.copy(objectRegion=box)
            else spec.copy(keepClear=spec.keepClear + (label to box)))
        regionToMark = null
    }
    fun cancelRegion() { regionToMark = null }
    private var lastFrameArrivalNs = 0L
    private var decisionPromptCode: String? = null
    var latest: FrameObs? = null
        private set
    var bestPhotos by mutableStateOf(emptyList<Pair<android.net.Uri, RankedPhoto>>())
        private set
    /** The photo the studio card suggests looks and background fixes for: the best of the last burst. */
    var studioPhoto by mutableStateOf<android.net.Uri?>(null)
        private set
    var studioSpec by mutableStateOf(spec)
        private set
    /** The vertical and horizontal cuts of the last shot, vertical first, when the shot asks for both orientations. */
    var orientationCuts by mutableStateOf<List<android.net.Uri>>(emptyList())
        private set

    suspend fun capturePhotos(camera: com.rehearsecam.camera.DeviceCamera, count: Int): Int {
        val sessionId = id
        val zoom = camera.zoom
        val front = latest?.frontCamera == true
        val shot = spec
        startArchive()
        val productRegion = latest?.objectBox ?: shot.objectRegion
        bestPhotos = emptyList()
        val saved = mutableListOf<android.net.Uri>()
        val photos = try {
            camera.burst(count) { uri, mode, ratio ->
                saved += uri
                archive?.submit { photo(uri,mode,ratio) }
            }
        } catch (c: kotlinx.coroutines.CancellationException) { throw c }
        catch (error: Exception) {
            if (saved.isEmpty()) throw error
            archive?.submit { saved.forEach { labelPhoto(it,"Saved before capture stopped") } }
            studioPhoto = saved.last()
            studioSpec = shot
            throw IllegalStateException("Saved ${saved.size} of $count photos. ${error.message.orEmpty()}",error)
        }
        if (id == sessionId) { studioSpec = shot; studioPhoto = photos.singleOrNull() }
        if (shot.bothOrientations && photos.isNotEmpty()) {
            val cuts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                photos.flatMap { runCatching { com.rehearsecam.perception.saveBothOrientations(camera.applicationContext, it, !shot.tracksObject, lookFor(shot)) }
                    .onFailure { android.util.Log.w("SessionController", "Couldn't cut both orientations", it) }.getOrDefault(emptyList()) }
            }
            if (id == sessionId) orientationCuts = cuts
        } else if (id == sessionId) orientationCuts = emptyList()
        if (photos.size == 1) archive?.submit { labelPhoto(photos.first(),"Single photo") }
        if (photos.size > 1) {
            val observations = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.rehearsecam.perception.measurePhotos(camera.applicationContext,photos,zoom,front,shot.tracksObject,productRegion)
                }
            } catch (c: kotlinx.coroutines.CancellationException) { throw c }
            catch (error: Exception) {
                if (id == sessionId) studioPhoto = photos.firstOrNull()
                archive?.submit { photos.forEach { labelPhoto(it,"Original photo") } }
                throw IllegalStateException("Saved ${photos.size} photos. Couldn't rank this burst.",error)
            }
            if (id == sessionId) {
                bestPhotos = engine.rankBurst(observations).map { photos[it.index] to it }
                studioPhoto = bestPhotos.firstOrNull()?.first
                val ranked = bestPhotos
                archive?.submit { ranked.forEach { (uri, rank) -> rankPhoto(uri, rank) } }
            }
        }
        val selectedLook = lookFor(shot)
        if (selectedLook != null) {
            for (uri in photos) {
                val edited = try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        com.rehearsecam.perception.saveEditedPhoto(camera.applicationContext,uri,selectedLook,false)
                    }
                } catch (c: kotlinx.coroutines.CancellationException) { throw c }
                catch (error: Exception) { throw IllegalStateException("Original photos saved. Couldn't save the ${selectedLook.name} copy.",error) }
                archive?.submit { photo(edited,CaptureMode.NONE,zoom); labelPhoto(edited,selectedLook.name) }
            }
        }
        if (id == sessionId) studioPhoto = (if (photos.size > 1) bestPhotos.firstOrNull()?.first else null) ?: photos.lastOrNull()
        return photos.size
    }

    private fun lookFor(shot: ShotSpec) = com.rehearsecam.perception.PhotoLooks.all.find {
        it.name == shot.look && it != com.rehearsecam.perception.PhotoLooks.ORIGINAL
    }

    fun crops(aspect: Aspect, width: Int, height: Int): List<CropKey> {
        val keys = engine.solveReframe(reviewedFrames,aspect,width,height)
        val first = keys.firstOrNull() ?: return keys
        return if (firstCaptureOffsetNs > 0) listOf(first.copy(tNanos = first.tNanos-firstCaptureOffsetNs)) + keys else keys
    }
    private fun defaultSpec(p: Profile) = ShotSpec(p, emptyList(), emptyMap(), p == Profile.DANCE,
        silentDuringTake = p == Profile.DANCE, levelMode = LevelMode.RELAXED,
        medium = if (p in listOf(Profile.TRAVEL,Profile.PRODUCT)) Medium.PHOTO else Medium.VIDEO,
        subject = if (p == Profile.PRODUCT) Subject.OBJECT else Subject.PERSON,
        // Spoken directions are the point of a hands-free camera. Sign mode stays visual: signers watch, not listen.
        guidance = if (p == Profile.SIGN) Guidance.VISUAL else Guidance.SPOKEN, customReview = true)
    fun changeSpec(value: ShotSpec) {
        if (state !in listOf(IDLE, PREFLIGHT, SETUP)) return
        questions = emptyList()
        previousSpec = spec
        canUndo = true
        revision++
        prompt = ""
        regionToMark = null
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
    fun rankTakes(takes: List<TakeReport>) = engine.rankTakes(takes)

    private var archiveStarted = false
    private fun startArchive() {
        val caps = device ?: return
        if (!archiveStarted) {
            archiveStarted = true
            persistConfiguration(caps)
        }
    }
    private fun persistConfiguration(caps: DeviceProfile) {
        val sessionId = id
        val shot = spec
        archive?.submit { open(sessionId, shot, caps) }
    }

    fun configure(device: DeviceProfile, force: Boolean = false) {
        if (!force && this.device == device) return
        this.device = device
        engine.configure(spec, device, language)
        if (archiveStarted) persistConfiguration(device)
    }

    fun observe(frame: FrameObs) {
        if (device == null) return
        lastFrameArrivalNs = System.nanoTime()
        latest = frame
        val result = sceneFilter(frame, engine.onFrame(frame, state))
        decision = result
        if (decisionPromptCode != null && result.findings.none { it.code == decisionPromptCode }) { prompt = ""; decisionPromptCode = null }
        result.utterances.firstOrNull()?.let { prompt = it.text; decisionPromptCode = it.findingCode }
        val captureNs = if (state == CAPTURE) {
            if (firstCaptureSensorNs == null) {
                firstCaptureSensorNs = frame.tNanos
                firstCaptureOffsetNs = (System.nanoTime()-captureStartedNs).coerceAtLeast(0)
            }
            firstCaptureOffsetNs + frame.tNanos - requireNotNull(firstCaptureSensorNs)
        } else null
        if (archiveStarted) archive?.submit { frame(frame, result, captureNs) }
        if (state == REHEARSAL || state == CAPTURE) frames.add(frame)
    }

    /**
     * A photo with nobody in it is a scene, not a portrait: once no face or shoulders have been seen for a moment,
     * drop the person coaching (limbs, stepping, distance, pose, auto zoom) and keep the camera advice that still
     * applies. "Shoot when ready" then fires once the phone is level and steady.
     */
    private fun sceneFilter(frame: FrameObs, raw: FrameDecision): FrameDecision {
        val photo = spec.isPhoto && !spec.tracksObject && state in listOf(SETUP, ARMED)
        if (!photo) { sceneOnly = false; personSeenNs = 0L; return raw }
        if (personInFrame(frame) || personSeenNs == 0L) personSeenNs = frame.tNanos
        val scene = sceneMode && profile == Profile.TRAVEL || frame.tNanos - personSeenNs > SCENE_AFTER_NS
        if (scene != sceneOnly) sceneOnly = scene
        if (!scene) { sceneSteadyNs = 0L; return raw }
        val findings = raw.findings.filter { it.code in SCENE_CODES }
        val settled = findings.none { it.severity != Priority.INFO }
        if (!settled || sceneSteadyNs == 0L) sceneSteadyNs = if (settled) frame.tNanos else 0L
        val fire = raw.fireShutter || state == ARMED && spec.trigger == Trigger.WHEN_READY && settled &&
            sceneSteadyNs != 0L && frame.tNanos - sceneSteadyNs > SCENE_STEADY_NS
        return raw.copy(findings = findings, utterances = raw.utterances.filter { it.findingCode in SCENE_CODES },
            camera = emptyList(), fireShutter = fire, framingReady = settled)
    }

    private fun personInFrame(frame: FrameObs): Boolean {
        if (frame.face != null) return true
        val pose = frame.pose ?: return false
        if (pose.size < 25) return false
        val shoulders = pose[11].visibility >= .6f && pose[12].visibility >= .6f
        return shoulders && (pose[0].visibility >= .6f || pose[23].visibility >= .6f || pose[24].visibility >= .6f)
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
            SETUP -> { startArchive(); showPlanner(false); plan = null; regionToMark = null; failedChecks = 0; unverifiedTake = false; REHEARSAL }
            REHEARSAL -> {
                val previous = plan
                if (previous != null && (System.nanoTime()-lastFrameArrivalNs > 750_000_000L || !hasVerificationWindow(frames))) {
                    prompt = "Repeat your widest movement in view for three continuous seconds."
                    return
                }
                val result = if (previous != null) engine.verify(frames) else null
                val next = result?.retryPlan ?: previous ?: engine.planFraming(frames, engine.calibrate(frames))
                val verified = result?.ok == true
                plan = next
                val envelope = decision?.envelope
                archive?.submit { plan(next, envelope, verified) }
                if (result != null) failedChecks = if (verified) 0 else failedChecks + 1
                if (verified) unverifiedTake = false
                else if (failedChecks >= RECORD_ANYWAY_AFTER)
                    prompt = "Still not fitting. Rehearse again, or say \"start\" to record anyway."
                if (verified) ARMED else REHEARSAL
            }
            ARMED -> {
                prompt = ""
                recordedMs = 0
                silentMs = 0
                loudMs = 0
                voicedMs = 0
                audioWarning = ""
                firstCaptureSensorNs = null
                firstCaptureOffsetNs = 0
                captureStartedNs = System.nanoTime()
                setupMs = (captureStartedNs-openedAtNs)/1_000_000
                recordingStart = captureStartedNs / 1_000_000
                gaps.clear(); gapStart = if (paused) 0L else null
                archive?.submit { beginTake() }
                CAPTURE
            }
            CAPTURE -> {
                prompt = ""
                closeGap()
                reviewedSpec = spec
                reviewedFrames = frames.toList()
                val reviewed = engine.review(reviewedFrames).onVideoClock(firstCaptureOffsetNs)
                if (!liveSupervision) gaps.add(Issue(0,takeTime(),"UNSUPERVISED_CAMERA",null,Priority.INFO))
                report = withUnverifiedNote(if (gaps.isEmpty()) reviewed else reviewed.copy(
                    scores = if (frames.isEmpty()) emptyMap() else reviewed.scores,
                    issues = (reviewed.issues+gaps).sortedBy { it.startMs }, outMs = maxOf(reviewed.outMs,takeTime()),
                    presetPassed = null, recommendation = "Review the unsupervised interval before using this take."), unverifiedTake)
                REVIEW
            }
            REVIEW -> {
                plan = null
                prompt = ""
                audioSummary = ""
                failedChecks = 0
                unverifiedTake = false
                device?.let { configure(it, true) }
                SETUP
            }
        }
        frames.clear()
    }

    var audioSummary by mutableStateOf("")
        private set

    fun recorded(uri: android.net.Uri, context: android.content.Context) {
        if (state != CAPTURE) return
        clearExports()
        media = uri
        val duration = recordedMs.takeIf { it > 0 } ?: takeTime()
        val origin = (frames.firstOrNull()?.tNanos ?: 0L) - firstCaptureOffsetNs
        frames.removeAll { it.tNanos - origin !in 0L..duration * 1_000_000L }
        advance()
        val result = report?.withinClip(duration) ?: return
        report = result
        if (dualPreview) saveVersions(context, uri, result, listOf(Version.WIDE, Version.VERTICAL))
        archive?.submit { endTake(uri, result, duration) }
        val sessionId = id
        val captured = reviewedFrames
        val offset = firstCaptureOffsetNs
        val shot = spec
        val configuredDevice = requireNotNull(device)
        val lang = language
        val recordedGaps = gaps.toList()
        val unverified = unverifiedTake
        audioSummary = "Checking recorded audio…"
        viewModelScope.launch {
            try {
                val info = com.rehearsecam.export.videoInfo(context,uri)
                val windows = com.rehearsecam.perception.recordedSound(context,uri)
                val summary = if (windows.isEmpty()) "No audio track" else {
                    val loudest = windows.values.maxOf { it.rmsDb }
                    val clipped = windows.values.maxOf { it.clippedFraction }
                    "Recorded audio · peak window ${loudest.toInt()} dBFS · worst clipping ${"%.1f".format(clipped*100)}%"
                }
                fun currentReview() = media == uri && state == REVIEW && id == sessionId
                if (currentReview()) { audioSummary = summary; reviewAudio = windows }
                if (captured.isEmpty()) return@launch
                val origin = captured.first().tNanos
                val enriched = captured.map { f ->
                    val ms = (offset + f.tNanos-origin)/1_000_000
                    f.copy(audio = windows.floorEntry(ms)?.value, recordedLandscape = info.width > info.height)
                }
                val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val replay = com.rehearsecam.engine.DefaultEngine()
                    replay.configure(shot,configuredDevice,lang)
                    replay.review(enriched).onVideoClock(offset)
                }
                val revised = withUnverifiedNote(if (recordedGaps.isEmpty()) updated else updated.copy(issues = (updated.issues+recordedGaps).sortedBy { it.startMs },
                    recommendation=result.recommendation,outMs=result.outMs,presetPassed=null), unverified)
                val introWindows = windows.headMap(30_000L,false).values
                val finalReport = if (shot.profile == Profile.TALK && introWindows.isNotEmpty()) {
                    val speech = introWindows.any { window -> window.labels.any { (label,score) ->
                        label.contains("speech",ignoreCase=true) && score >= .5f
                    } }
                    revised.copy(scores = revised.scores + ("speech_in_first_30_seconds" to if (speech) 1f else 0f))
                } else revised
                val bounded = finalReport.withinClip(info.durationMs)
                if (currentReview()) {
                    reviewedFrames = enriched
                    report = bounded
                }
                archive?.submit { reviseAudio(sessionId,uri,enriched,bounded,offset) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { if (media == uri) audioSummary = "Recorded audio analysis unavailable" }
        }
    }

    private fun TakeReport.withinClip(duration: Long) = copy(
        inMs = inMs.coerceIn(0,duration), outMs = outMs.coerceIn(inMs.coerceIn(0,duration),duration),
        issues = issues.filter { it.startMs <= duration && it.endMs >= 0 }.map {
            it.copy(startMs = it.startMs.coerceIn(0,duration), endMs = it.endMs.coerceIn(0,duration))
        })

    private fun TakeReport.onVideoClock(offsetNs: Long): TakeReport {
        val ms = offsetNs / 1_000_000
        if (ms == 0L) return this
        return copy(inMs=inMs+ms,outMs=outMs+ms,issues=issues.map { it.copy(startMs=it.startMs+ms,endMs=it.endMs+ms) })
    }

    override fun onCleared() { archive?.close() }

    companion object { const val RECORD_ANYWAY_AFTER = 2 }

    fun finish() {
        archiveStarted = false
        archive?.submit { finish() }
        id = java.util.UUID.randomUUID().toString()
        openedAtNs = System.nanoTime()
        reviewedFrames = emptyList()
        clearExports()
        reference = null
        referenceRegion = null
        dualPreview = false
        checkingMovement = false
        moveCheck = ""
        orientationCuts = emptyList()
        latest = null
        regionToMark = null
        device = null
        media = null
        bestPhotos = emptyList()
        studioPhoto = null
        plan = null
        failedChecks = 0
        unverifiedTake = false
        state = IDLE
        revision++
        showPlanner(false)
        previousSpec = null
        canUndo = false
        conversation = emptyList()
        spec = defaultSpec(profile).copy(levelMode=spec.levelMode)
        frames.clear()
        report = null
        decision = null
        prompt = ""
    }
}

/** No person for this long turns a photo into a scene shot. */
private const val SCENE_AFTER_NS = 1_200_000_000L
/** How long a scene must stay level and steady before "shoot when ready" fires. */
private const val SCENE_STEADY_NS = 1_000_000_000L
/** Advice that still applies to a photo of a scene: the phone, the light and the lens, never the person. */
private val SCENE_CODES = setOf("TILT", "PHONE_MOVED", "COLOUR_CAST", "LOW_LIGHT", "WIPE_LENS", "COUNTDOWN")
