package com.rehearsecam.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.util.Range
import android.util.Size
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.rehearsecam.contracts.CameraCommand
import com.rehearsecam.contracts.CaptureMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors

/** Main-thread camera owner. The analyzer borrows the image only during its callback. */
class DeviceCamera(private val context: Context, private val owner: LifecycleOwner,
    private val view: PreviewView, private val analyze: (ImageProxy, Float, Boolean) -> Unit,
    private val closeAnalyzer: () -> Unit, private val analysisError: (String) -> Unit) : AutoCloseable {
    @Volatile var recordingAudio: ((java.nio.ByteBuffer, Int, Int) -> Unit)? = null
    private val main = ContextCompat.getMainExecutor(context)
    private val cameraDispatcher = main.asCoroutineDispatcher()
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var provider: ProcessCameraProvider
    private lateinit var camera: Camera
    private lateinit var still: ImageCapture
    private lateinit var video: VideoCapture<Recorder>
    private var recording: Recording? = null
    private var bound = emptyArray<UseCase>()
    private var combined = false
    private var fps: Int? = null
    private var stabilisation = false
    private var boundStabilisation = false
    private var closed = false
    private var streamRetries = 0
    private var detachStateObserver: (() -> Unit)? = null
    private var extensions: androidx.camera.extensions.ExtensionsManager? = null
    private var photoMode = CaptureMode.NONE
    var bindMs = 0L
        private set
    var lastPhotoBindMs: Long? = null
        private set
    lateinit var profile: com.rehearsecam.contracts.DeviceProfile
        private set
    internal var selector = CameraSelector.DEFAULT_BACK_CAMERA
        private set

    private var portraitCrop: Boolean? = null

    suspend fun setPortraitCrop(value: Boolean?) = withContext(cameraDispatcher) {
        if (value == portraitCrop) return@withContext
        check(recording == null)
        val previous = portraitCrop
        val currentZoom = zoom
        portraitCrop = value
        try { bind() } catch (e: Exception) { portraitCrop = previous; bind(); throw e }
        if (zoom != currentZoom) execute(CameraCommand.SetZoom(currentZoom))
    }

    suspend fun open(frontPreferred: Boolean = false, capabilitiesChanged: () -> Unit = {}) = withContext(cameraDispatcher) {
        provider = ProcessCameraProvider.getInstance(context).await()
        if (frontPreferred && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) selector = CameraSelector.DEFAULT_FRONT_CAMERA
        if (!provider.hasCamera(selector)) selector = CameraSelector.DEFAULT_FRONT_CAMERA
        bind()
        // Vendor extension discovery can finish much later than the ordinary camera on cold start.
        val discovery = androidx.camera.extensions.ExtensionsManager.getInstanceAsync(context, provider)
        discovery.addListener({
            if (!closed && ::camera.isInitialized) {
                try {
                    extensions = discovery.get()
                    profile = readProfile(camera.cameraInfo, selector, extensions, profile.analysisWidthPx)
                    capabilitiesChanged()
                } catch (e: java.util.concurrent.ExecutionException) {
                    android.util.Log.i("Solake", "Vendor camera extensions unavailable", e)
                }
            }
        }, main)
    }

    fun switchLens() {
        check(recording == null)
        val previous = selector
        val next = if (previous == CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        require(provider.hasCamera(next)) { "Other lens unavailable" }
        streamRetries = 0
        lastMeter = null
        selector = next
        stabilisation = false
        fps = null
        photoMode = CaptureMode.NONE
        try { bind() } catch (e: Exception) { selector = previous; bind(); throw e }
    }

    private fun bind(photoOnly: Boolean = false, videoOnly: Boolean = false) {
        check(!closed && recording == null)
        val start = android.os.SystemClock.elapsedRealtime()
        val activeSelector = if (photoOnly && photoMode != CaptureMode.NONE)
            requireNotNull(extensions).getExtensionEnabledCameraSelector(selector, extensionIds.getValue(photoMode))
            else selector
        detachStateObserver?.invoke()
        detachStateObserver = null
        if (bound.isNotEmpty()) provider.unbind(*bound)
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setTargetResolution(Size(640, 480))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val front = selector == CameraSelector.DEFAULT_FRONT_CAMERA
        var failed = false
        analysis.setAnalyzer(worker) { image ->
            try {
                if (!failed && ::camera.isInitialized) analyze(image, camera.cameraInfo.zoomState.value?.zoomRatio ?: 1f, front)
            } catch (e: Exception) {
                failed = true
                main.execute { if (!closed) analysisError(e.message ?: "Frame analysis unavailable") }
            } catch (e: UnsatisfiedLinkError) {
                failed = true
                main.execute { if (!closed) analysisError("Perception runtime unavailable for this CPU") }
            } finally { image.close() }
        }
        still = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
        val recorder = Recorder.Builder().observeRecordingAudio { recordingAudio }.setQualitySelector(QualitySelector.fromOrderedList(
            if (streamRetries == 0) listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD) else listOf(Quality.HD,Quality.SD),
            FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))).build()
        video = VideoCapture.Builder(recorder).apply {
            fps?.let { setTargetFrameRate(Range(it, it)) }
            setVideoStabilizationEnabled(stabilisation)
        }.build()
        boundStabilisation = stabilisation
        val groups = when {
            photoOnly -> listOf(arrayOf<UseCase>(preview, still))
            videoOnly -> listOf(arrayOf<UseCase>(preview, video), arrayOf<UseCase>(video))
            streamRetries >= 2 -> listOf(arrayOf<UseCase>(preview,analysis))
            else -> listOf(arrayOf<UseCase>(preview, analysis, still, video), arrayOf<UseCase>(preview, analysis, video),
                arrayOf<UseCase>(preview, analysis))
        }
        var failure: IllegalArgumentException? = null
        for (group in groups) {
            try {
                val rotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                val portrait = portraitCrop ?: (context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT)
                val ratio = if (portrait) android.util.Rational(9,16) else android.util.Rational(16,9)
                val shared = UseCaseGroup.Builder().setViewPort(ViewPort.Builder(ratio, rotation)
                    .setScaleType(ViewPort.FILL_CENTER).build())
                group.forEach(shared::addUseCase)
                camera = provider.bindToLifecycle(owner, activeSelector, shared.build())
                bindMs = android.os.SystemClock.elapsedRealtime() - start
                if (photoOnly) lastPhotoBindMs = bindMs else profile = readProfile(camera.cameraInfo, selector,
                    extensions, analysis.resolutionInfo?.resolution?.width ?: 640)
                bound = group
                combined = still in group && video in group
                if (!photoOnly && !videoOnly) watchStream(group)
                return
            } catch (e: IllegalArgumentException) {
                provider.unbind(*group)
                failure = e
            }
        }
        throw requireNotNull(failure)
    }

    /** Camera2 can report a late preview surface or a rejected stream configuration after binding succeeds. */
    private fun watchStream(group: Array<UseCase>) {
        val states = camera.cameraInfo.cameraState
        val observer = androidx.lifecycle.Observer<CameraState> { state ->
            if (state.error?.code == CameraState.ERROR_STREAM_CONFIG) {
                view.postDelayed({
                    if (!closed && recording == null && bound === group &&
                        states.value?.error?.code == CameraState.ERROR_STREAM_CONFIG) {
                        if (streamRetries >= 2) analysisError("Camera preview unavailable. Switch cameras or reopen setup.")
                        else {
                            streamRetries++
                            fps = null
                            stabilisation = false
                            try { bind() } catch (error: RuntimeException) {
                                analysisError(error.message ?: "Camera recovery failed")
                            }
                        }
                    }
                },500)
            }
        }
        detachStateObserver = { states.removeObserver(observer) }
        states.observe(owner,observer)
    }

    suspend fun execute(command: CameraCommand): Unit = withContext(cameraDispatcher) {
        when (command) {
            is CameraCommand.SetZoom -> {
                val zoom = requireNotNull(camera.cameraInfo.zoomState.value)
                camera.cameraControl.setZoomRatio(command.ratio.coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio)).await()
            }
            is CameraCommand.SetExposureSteps -> {
                val exposure = camera.cameraInfo.exposureState
                require(exposure.isExposureCompensationSupported) { "Exposure compensation unavailable" }
                camera.cameraControl.setExposureCompensationIndex(exposure.exposureCompensationRange.clamp(command.steps)).await()
            }
            is CameraCommand.MeterOn -> {
                val box = command.box
                val x = ((box.x0 + box.x1) / 2).coerceIn(0f, 1f)
                val y = ((box.y0 + box.y1) / 2).coerceIn(0f, 1f)
                val previewX = if (selector == CameraSelector.DEFAULT_FRONT_CAMERA) 1f-x else x
                val point = view.meteringPointFactory.createPoint(previewX*view.width, y*view.height)
                val action = FocusMeteringAction.Builder(point).build()
                require(camera.cameraInfo.isFocusMeteringSupported(action)) { "Metering unavailable" }
                camera.cameraControl.startFocusAndMetering(action).await()
                lastMeter = command
            }
            is CameraCommand.LowLightBoost -> {
                if (!camera.cameraInfo.isLowLightBoostSupported && !command.on) return@withContext
                require(camera.cameraInfo.isLowLightBoostSupported) { "Low-light boost unavailable" }
                camera.cameraControl.enableLowLightBoostAsync(command.on).await()
            }
            is CameraCommand.SetStabilisation -> {
                stabilisation = command.on && Recorder.getVideoCapabilities(camera.cameraInfo).isStabilizationSupported
            }
            is CameraCommand.SetFps -> {
                if (fps == command.fps) return@withContext
                check(recording == null) { "Frame rate changes apply before recording" }
                require(camera.cameraInfo.supportedFrameRateRanges.any { it.contains(command.fps) }) { "Frame rate unavailable" }
                val previous = fps
                fps = command.fps
                try { bind() } catch (e: Exception) { fps = previous; bind(); throw e }
            }
            is CameraCommand.SetMode -> {
                if (command.mode == CaptureMode.NONE) { photoMode = CaptureMode.NONE; return@withContext }
                require(command.mode in profile.modes) { "Extension unavailable" }
                photoMode = command.mode
            }
        }
    }

    private var lastMeter: CameraCommand.MeterOn? = null
    suspend fun burst(count: Int, onSaved: (Uri, CaptureMode, Float) -> Unit): List<Uri> = withContext(cameraDispatcher) {
        require(count in 1..8)
        check(recording == null)
        val rebind = !combined || photoMode != CaptureMode.NONE
        val beforeZoom = zoom
        val beforeExposure = camera.cameraInfo.exposureState.exposureCompensationIndex
        val focus = lastMeter
        suspend fun restoreSettings() {
            if (beforeZoom != zoom) execute(CameraCommand.SetZoom(beforeZoom))
            if (camera.cameraInfo.exposureState.isExposureCompensationSupported && beforeExposure != camera.cameraInfo.exposureState.exposureCompensationIndex)
                execute(CameraCommand.SetExposureSteps(beforeExposure))
            if (focus != null) try { execute(focus) } catch (_: IllegalArgumentException) { /* Extension uses continuous AF. */ }
        }
        val saved = mutableListOf<Uri>()
        try {
            if (rebind) { bind(photoOnly = true); restoreSettings() }
            repeat(count) {
                val output = ImageCapture.OutputFileOptions.Builder(context.contentResolver,
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values("Pictures", "jpg", "image/jpeg")).build()
                val result = CompletableDeferred<Uri>()
                still.takePicture(output, main, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        val uri = output.savedUri
                        if (uri == null) result.completeExceptionally(IllegalStateException("Missing photo URI"))
                        else result.complete(uri)
                    }
                    override fun onError(e: ImageCaptureException) { result.completeExceptionally(e) }
                })
                val uri = result.await()
                saved.add(uri)
                onSaved(uri, photoMode, camera.cameraInfo.zoomState.value?.zoomRatio ?: 1f)
            }
        } finally { if (rebind && !closed) { bind(); restoreSettings() } }
        saved
    }

    val applicationContext get() = context.applicationContext
    val supportsBoost get() = ::camera.isInitialized && camera.cameraInfo.isLowLightBoostSupported
    val supervisesVideo get() = ::video.isInitialized && video in bound && bound.any { it is ImageAnalysis }

    fun start(limitSeconds: Int? = null, onStarted: () -> Unit, onProgress: (Long,Long,Double?) -> Unit, onFinish: (Uri?, String?) -> Unit) {
        check(recording == null)
        if (boundStabilisation != stabilisation) {
            try { bind() } catch (e: IllegalArgumentException) {
                stabilisation = false
                bind()
            }
        }
        if (video !in bound) bind(videoOnly = true)
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values("Movies", "mp4", "video/mp4"))
            .apply { limitSeconds?.let { setDurationLimitMillis(it * 1000L) } }
            .build()
        val pending = video.output.prepareRecording(context, output)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pending.withAudioEnabled()
        }
        recording = pending.start(main) { event ->
            when (event) {
                is VideoRecordEvent.Start -> if (!closed) onStarted()
                is VideoRecordEvent.Status -> if (!closed) onProgress(event.recordingStats.recordedDurationNanos/1_000_000,
                    event.recordingStats.numBytesRecorded, event.recordingStats.audioStats.let { audio ->
                        audio.audioAmplitude.takeIf { audio.audioState == AudioStats.AUDIO_STATE_ACTIVE && it in 0.0..1.0 }
                    })
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    val timedEnd = limitSeconds != null && event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED &&
                        event.recordingStats.numBytesRecorded > 0 && event.outputResults.outputUri != Uri.EMPTY
                    if (event.hasError() && !timedEnd) onFinish(null, "Recording failed (${event.error})")
                    else {
                        onProgress(event.recordingStats.recordedDurationNanos / 1_000_000,
                            event.recordingStats.numBytesRecorded, null)
                        onFinish(event.outputResults.outputUri, null)
                    }
                }
            }
        }
    }
    fun torch(on: Boolean) {
        if (!closed && ::camera.isInitialized && camera.cameraInfo.hasFlashUnit()) camera.cameraControl.enableTorch(on)
    }
    val zoom: Float get() = camera.cameraInfo.zoomState.value?.zoomRatio ?: 1f
    fun stop() { recording?.stop() }

    private fun values(folder: String, ext: String, mime: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "Solake-${UUID.randomUUID()}.$ext")
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Solake")
    }

    override fun close() {
        if (closed) return
        closed = true
        detachStateObserver?.invoke()
        detachStateObserver = null
        recording?.close()
        if (bound.isNotEmpty()) provider.unbind(*bound)
        worker.execute(closeAnalyzer)
        worker.shutdown()
    }
}
