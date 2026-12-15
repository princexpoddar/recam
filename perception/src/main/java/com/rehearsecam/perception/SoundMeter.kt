package com.rehearsecam.perception

import android.content.Context
import android.media.AudioRecord
import com.rehearsecam.contracts.AudioObs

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
                YamNet(context).use { classifier ->
                    val format = android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(16000).setChannelMask(android.media.AudioFormat.CHANNEL_IN_MONO).build()
                    val record = AudioRecord.Builder().setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(format).setBufferSizeInBytes(64000).build()
                    val samples = FloatArray(record.sampleRate)
                    try {
                        if (!active) return@thread
                        record.startRecording()
                        while (active) {
                            var total = 0
                            while (active && total < samples.size) {
                                val n = record.read(samples,total,minOf(samples.size-total,record.sampleRate/20),AudioRecord.READ_BLOCKING)
                                if (n <= 0) return@thread
                                total += n
                            }
                            if (!active) break
                            latest = classifier.classify(samples,record.sampleRate)
                        }
                    } finally { record.release() }
                }
            } catch (e: Exception) { android.util.Log.w("SoundMeter","Microphone analysis unavailable",e) }
            catch (e: LinkageError) { android.util.Log.w("SoundMeter","Audio runtime unavailable",e) }
            finally { latest = null }
        }
    }
    override fun close() {
        active = false
        latest = null
    }
}
