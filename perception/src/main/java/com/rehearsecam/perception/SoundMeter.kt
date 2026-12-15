package com.rehearsecam.perception

import android.content.Context
import android.media.AudioRecord
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier
import com.google.mediapipe.tasks.core.BaseOptions
import com.rehearsecam.contracts.AudioObs
import kotlin.math.*

/** One microphone owner at a time. Stop the meter before speech input or CameraX recording. */
class SoundMeter(private val context: Context) : AutoCloseable {
    @Volatile var latest: AudioObs? = null
        private set
    private var worker: Thread? = null
    @Volatile private var active = false
    fun start() {
        if (worker != null) return
        active = true
        worker = kotlin.concurrent.thread(name = "rehearse-audio") {
            try {
                val options = AudioClassifier.AudioClassifierOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("yamnet.task").build()).setMaxResults(5).build()
                AudioClassifier.createFromOptions(context,options).use { classifier ->
                    val record = classifier.createAudioRecord()
                    val samples = FloatArray(record.sampleRate)
                    val data = com.google.mediapipe.tasks.components.containers.AudioData.create(record.format,samples.size)
                    try {
                        if (!active) return@thread
                        record.startRecording()
                        while (active) {
                            var total = 0
                            while (active && total < samples.size) {
                                val n = record.read(samples,total,samples.size-total,AudioRecord.READ_BLOCKING)
                                if (n <= 0) return@thread
                                total += n
                            }
                            if (!active) break
                            data.load(samples)
                            val labels = classifier.classify(data).classificationResults().flatMap { it.classifications() }
                                .flatMap { it.categories() }.associate { it.categoryName() to it.score() }
                            val rms = sqrt(samples.sumOf { it.toDouble()*it } / total)
                            latest = AudioObs((20*log10(rms.coerceAtLeast(.000001))).toFloat(),
                                samples.count { abs(it) >= .99f }.toFloat()/total,labels)
                        }
                    } finally { record.release() }
                }
            } catch (e: Exception) { android.util.Log.w("SoundMeter","Microphone analysis unavailable",e) }
            finally { latest = null }
        }
    }
    override fun close() {
        active = false
        latest = null
    }
}
