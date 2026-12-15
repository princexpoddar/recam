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
    @Volatile var profile = Profile.DANCE
    @Volatile var thermal = ThermalPolicy.FULL
    private var lastAnalysis = -1L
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
    private val poseTask = lazy { model("pose") { base ->
        PoseLandmarker.createFromOptions(context, PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base).setRunningMode(RunningMode.VIDEO).build())
    } }
    private val handTask = lazy { model("gesture") { base ->
        GestureRecognizer.createFromOptions(context, GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(base).setNumHands(2).setRunningMode(RunningMode.VIDEO).build())
    } }
    private val faceTask = lazy { model("face") { base ->
        FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base).setOutputFaceBlendshapes(true).setRunningMode(RunningMode.VIDEO).build())
    } }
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
        if (schedule.maxHz == 0 || lastAnalysis >= 0 && (time-lastAnalysis)*schedule.maxHz < 1000) return
        lastAnalysis = time
        if (schedule.poseOnly) { hands = emptyList(); face = null }
        val capture = stage == SessionState.CAPTURE
        val rehearsal = stage == SessionState.REHEARSAL
        fun due(last: Long, hz: Int) = last < 0 || (time - last) * hz >= 1000
        val runPose = due(lastPose, if (rehearsal) 30 else 15)
        val runHand = !schedule.poseOnly && due(lastHand, if (rehearsal && profile == Profile.SIGN) 15 else 5)
        val runFace = !schedule.poseOnly && due(lastFace, if (capture) 5 else if (rehearsal) 15 else 7)
        if (!runPose && !runHand && !runFace) return
        val raw = image.toBitmap()
        val crop = image.cropRect
        val matrix = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
        val upright = Bitmap.createBitmap(raw, crop.left, crop.top, crop.width(), crop.height(), matrix, false)
        val mp = BitmapImageBuilder(upright).build()
        try {
            if (runPose) {
                val result = poseTask.value.detectForVideo(mp, time)
                pose = result.landmarks().firstOrNull()?.map(::landmark)
                world = result.worldLandmarks().firstOrNull()?.map { Lm(it.x(), it.y(), it.z(), it.visibility().orElse(1f)) }
                lastPose = time
            }
            if (runHand) {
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
            if (runFace) {
                val result = faceTask.value.detectForVideo(mp, time)
                val blend = result.faceBlendshapes().orElse(emptyList()).firstOrNull().orEmpty()
                fun openness(key: String) = blend.find { it.categoryName() == key }?.let { 1f - it.score() }
                face = result.faceLandmarks().firstOrNull()?.map(::landmark)?.let {
                    bounds(it)?.let { box -> FaceObs(box, openness("eyeBlinkLeft"), openness("eyeBlinkRight")) }
                }
                lastFace = time
            }
            val q = quality(image, face?.box, pose?.let(::bounds))
            contrast = q.contrast
            val obs = FrameObs(image.imageInfo.timestamp, zoom, front, pose, world, hands, face,
                q.luma, q.chroma, q.sharpness, imu.read(), null)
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
        if (handTask.isInitialized()) handTask.value.close()
        if (faceTask.isInitialized()) faceTask.value.close()
        imu.close()
    }
}
