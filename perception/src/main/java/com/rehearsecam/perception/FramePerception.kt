package com.rehearsecam.perception

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.rehearsecam.contracts.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** analyze and close run on the camera's single analysis thread, as required by the GPU delegate. */
class FramePerception(private val context: Context) : AutoCloseable {
    @Volatile var state = SessionState.IDLE
    @Volatile var objectRegion: NormRect? = null
    @Volatile var studioPreview = false
    val studioImage = kotlinx.coroutines.flow.MutableStateFlow<Bitmap?>(null)
    private var lastStudioImageMs = -1000L
    @Volatile var objectOnly = false
    @Volatile var watchGestures = false
    private val productTracker = ProductTracker()
    @Volatile var profile = Profile.DANCE
    @Volatile var thermal = ThermalPolicy.FULL
    @Volatile var preparingVoice = false
    private var lastAnalysis = -1L
    @Volatile var lowHandContrast = false
        private set
    @Volatile var contrast: Float = 0f
        private set
    private val updates = MutableSharedFlow<FrameObs>(extraBufferCapacity = 4)
    val frames = updates.asSharedFlow()
    private val imu = MotionSensors(context)
    private fun <T> model(name: String, load: (BaseOptions) -> T): T {
        fun options(delegate: Delegate) = BaseOptions.builder().setModelAssetPath("$name.task").setDelegate(delegate).build()
        val graphics = context.getSystemService(android.app.ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion
        if (graphics < 0x30001 || android.os.Build.HARDWARE in setOf("ranchu","goldfish")) return load(options(Delegate.CPU))
        return try { load(options(Delegate.GPU)) } catch (e: RuntimeException) { load(options(Delegate.CPU)) }
    }
    @Volatile var logSecondPerson = false
    private fun poseModel(count: Int) = lazy { model("pose") { base ->
        PoseLandmarker.createFromOptions(context, PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base).setNumPoses(count).setRunningMode(RunningMode.VIDEO).build())
    } }
    private val poseTask = poseModel(1)
    private val duetTask = poseModel(2)
    private var additionalPoses = emptyList<List<Lm>>()
    private var additionalWorlds = emptyList<List<Lm>>()
    private val handTask = lazy { model("gesture") { base ->
        GestureRecognizer.createFromOptions(context, GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(base).setNumHands(2).setRunningMode(RunningMode.VIDEO).build())
    } }
    private val faceTask = lazy { model("face") { base ->
        FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base).setOutputFaceBlendshapes(true).setRunningMode(RunningMode.VIDEO).build())
    } }
    private val segmenter = lazy { model("selfie") { base ->
        val options = com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.VIDEO).setOutputConfidenceMasks(true).build()
        com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter.createFromOptions(context,options)
    } }
    @Volatile var audio: SoundMeter? = null
    private var lastMask = -1L
    private var mask: NormRect? = null
    private var lastPose = -1L
    private var lastHand = -1L
    private var lastFace = -1L
    private var pose: List<Lm>? = null
    private var world: List<Lm>? = null
    private var hands = emptyList<HandObs>()
    private var face: FaceObs? = null

    fun analyze(image: ImageProxy, zoom: Float, front: Boolean) {
        val stage = state
        if (stage == SessionState.IDLE || stage == SessionState.REVIEW) return
        val time = image.imageInfo.timestamp / 1_000_000
        val schedule = thermal
        if (!studioPreview && studioImage.value != null) studioImage.value = null
        if (schedule.maxHz == 0 || lastAnalysis >= 0 && (time-lastAnalysis)*schedule.maxHz < 1000) return
        lastAnalysis = time
        // Preflight uses exposure, sharpness and motion. Let speech finish its cold start
        // before loading the pose, hand, face and segmentation networks alongside it.
        if (stage in listOf(SessionState.SETUP, SessionState.PREFLIGHT) && preparingVoice) {
            val q = quality(image, null, null)
            contrast = q.contrast
            val frame = FrameObs(image.imageInfo.timestamp, zoom, front, null, null, emptyList(), null,
                q.luma, q.chroma, q.sharpness, imu.read(), audio?.latest)
            if (!updates.tryEmit(frame)) runBlocking { updates.emit(frame) }
            return
        }
        if (schedule.poseOnly) { hands = emptyList(); face = null }
        val capture = stage == SessionState.CAPTURE
        val rehearsal = stage == SessionState.REHEARSAL
        fun due(last: Long, hz: Int) = last < 0 || (time - last) * hz >= 1000
        // While the creator waits for a thumb cue, give hand inference priority over framing checks.
        val awaitingThumb = stage == SessionState.ARMED && watchGestures && !schedule.poseOnly
        val runPose = due(lastPose, if (awaitingThumb) 2 else if (rehearsal) 30 else 15)
        val runHand = !schedule.poseOnly && due(lastHand, if (awaitingThumb) 8 else if (rehearsal && profile == Profile.SIGN) 15 else 5)
        val runFace = !schedule.poseOnly && due(lastFace, if (awaitingThumb) 1 else if (capture) 5 else if (rehearsal) 15 else 7)
        if (!runPose && !runHand && !runFace) return
        if (objectOnly && lastPose >= 0 && time - lastPose < 90) return
        val detectHands = runHand && (!objectOnly || watchGestures)
        if (objectOnly) lastPose = time
        val raw = image.toBitmap()
        val crop = image.cropRect
        val matrix = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
        val upright = Bitmap.createBitmap(raw, crop.left, crop.top, crop.width(), crop.height(), matrix, false)
        if (studioPreview && time - lastStudioImageMs >= 250) {
            val scale = minOf(1f, 256f / maxOf(upright.width, upright.height))
            val small = Bitmap.createScaledBitmap(upright, maxOf(1, (scale * upright.width).toInt()),
                maxOf(1, (scale * upright.height).toInt()), true)
            studioImage.value = if (small === upright) upright.copy(Bitmap.Config.ARGB_8888, false) else small
            lastStudioImageMs = time
        } else if (!studioPreview) studioImage.value = null
        val mp = BitmapImageBuilder(upright).build()
        try {
            val product = productTracker.update(upright, objectRegion)
            if (objectOnly) { pose = null; world = null; face = null; hands = emptyList(); additionalPoses = emptyList(); additionalWorlds = emptyList() }
            if (runPose && !objectOnly) {
                val result = (if (logSecondPerson) duetTask else poseTask).value.detectForVideo(mp,time)
                additionalPoses = result.landmarks().drop(1).map { points -> points.map(::landmark) }
                additionalWorlds = result.worldLandmarks().drop(1).map { points ->
                    points.map { Lm(it.x(),it.y(),it.z(),it.visibility().orElse(1f)) }
                }
                pose = result.landmarks().firstOrNull()?.map(::landmark)
                world = result.worldLandmarks().firstOrNull()?.map { Lm(it.x(), it.y(), it.z(), it.visibility().orElse(1f)) }
                lastPose = time
            }
            if (detectHands) {
                val result = handTask.value.recognizeForVideo(mp, time)
                hands = result.landmarks().mapIndexed { index, points ->
                    val category = result.gestures().getOrNull(index)?.maxByOrNull { it.score() }
                    val handed = result.handedness().getOrNull(index)?.maxByOrNull { it.score() }
                    val gesture = when (category?.categoryName()) {
                        "Thumb_Up" -> Gesture.THUMB_UP
                        "Open_Palm" -> Gesture.OPEN_PALM
                        "Victory" -> Gesture.VICTORY
                        "Closed_Fist" -> Gesture.CLOSED_FIST
                        "Pointing_Up" -> Gesture.POINTING_UP
                        else -> Gesture.NONE
                    }
                    HandObs(points.map(::landmark), handed?.categoryName() == "Right", gesture, category?.score() ?: 0f)
                }
                lastHand = time
            }
            if (runFace && !objectOnly) {
                val result = faceTask.value.detectForVideo(mp, time)
                val blend = result.faceBlendshapes().orElse(emptyList()).firstOrNull().orEmpty()
                fun openness(key: String) = blend.find { it.categoryName() == key }?.let { 1f - it.score() }
                face = result.faceLandmarks().firstOrNull()?.map(::landmark)?.let {
                    bounds(it)?.let { box -> FaceObs(box, openness("eyeBlinkLeft"), openness("eyeBlinkRight")) }
                }
                lastFace = time
            }
            if (awaitingThumb || profile != Profile.TRAVEL || schedule != ThermalPolicy.FULL) mask = null
            else if (lastMask < 0 || time-lastMask >= (if (capture) 2000 else 1000)) {
                val masks = segmenter.value.segmentForVideo(mp,time).confidenceMasks().orElse(emptyList())
                try {
                    mask = masks.lastOrNull()?.let { imageMask ->
                        val values = com.google.mediapipe.framework.image.ByteBufferExtractor.extract(imageMask)
                            .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
                        val w = imageMask.width
                        val h = imageMask.height
                        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
                        for (y in 0 until h step 2) for (x in 0 until w step 2) {
                            if (values[y*w+x] > .5f) {
                                x0 = minOf(x0,x); x1 = maxOf(x1,x)
                                y0 = minOf(y0,y); y1 = maxOf(y1,y)
                            }
                        }
                        if (x1 < x0) null else NormRect(x0.toFloat()/w,y0.toFloat()/h,
                            minOf(w,x1+2).toFloat()/w,minOf(h,y1+2).toFloat()/h)
                    }
                } finally { masks.forEach { it.close() } }
                lastMask = time
            }
            val palms = if (profile == Profile.SIGN) hands.mapNotNull { hand ->
                bounds(listOf(0,5,9,13,17).mapNotNull(hand.landmarks::getOrNull))
            } else emptyList()
            val q = quality(image, product ?: face?.box, product ?: pose?.let(::bounds), palms)
            lowHandContrast = q.handContrast?.let { it < .08f } == true
            contrast = q.contrast
            val obs = FrameObs(image.imageInfo.timestamp, zoom, front, pose, world, hands, face,
                q.luma, q.chroma, q.sharpness, imu.read(), audio?.latest, mask,
                freshHands = detectHands, otherPoses = additionalPoses, otherPosesWorld = additionalWorlds, objectBox = product, objectLuma = q.luma.face.takeIf { product != null })
            if (!updates.tryEmit(obs)) runBlocking { updates.emit(obs) }
        } finally {
            mp.close()
            if (upright !== raw) upright.recycle()
            raw.recycle()
        }
    }

    private fun landmark(p: NormalizedLandmark) = Lm(p.x(),p.y(),p.z(),p.visibility().orElse(1f))
    private fun bounds(points: List<Lm>): NormRect? {
        val visible = points.filter { it.visibility >= .4f }
        if (visible.isEmpty()) return null
        return NormRect(visible.minOf { it.x }, visible.minOf { it.y }, visible.maxOf { it.x }, visible.maxOf { it.y })
    }

    override fun close() {
        if (poseTask.isInitialized()) poseTask.value.close()
        if (duetTask.isInitialized()) duetTask.value.close()
        if (handTask.isInitialized()) handTask.value.close()
        if (faceTask.isInitialized()) faceTask.value.close()
        if (segmenter.isInitialized()) segmenter.value.close()
        studioImage.value = null
        imu.close()
    }
}
