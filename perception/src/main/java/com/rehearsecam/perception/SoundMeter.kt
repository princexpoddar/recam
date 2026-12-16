package com.rehearsecam.perception

import android.content.Context
import android.media.AudioRecord
import com.rehearsecam.contracts.AudioObs

/** When voice owns the microphone, classify the same PCM on a separate worker. */
class SoundMeter(private val context: Context) : AutoCloseable {
    @Volatile var latest: AudioObs? = null
        private set
    private var worker: Thread? = null
    @Volatile private var active = false
    private val windows = java.util.concurrent.ArrayBlockingQueue<FloatArray>(1)
    private var window = FloatArray(16_000)
    private var filled = 0
    private var fromVoice = false

    // Called only by the serial voice worker. Never block the recognizer on audio classification.
    fun accept(samples: ShortArray, count: Int) {
        if (!active) return
        for (i in 0 until count) {
            window[filled++] = samples[i] / 32768f
            if (filled == window.size) {
                if (windows.offer(window)) window = FloatArray(16_000)
                filled = 0
            }
        }
    }

    fun startFromVoice() {
        if (worker != null) return
        fromVoice = true
        active = true
        worker = kotlin.concurrent.thread(name = "solake-voice-meter") {
            try {
                // Wait for real audio before loading YAMNet, especially on a cold start.
                var samples = windows.take()
                YamNet(context).use { classifier ->
                    while (active) {
                        latest = classifier.classify(samples, 16_000)
                        if (!active) break
                        samples = windows.take()
                    }
                }
            } catch (_: InterruptedException) {
                // The camera moved to another stage or released the microphone.
            } catch (e: Exception) { android.util.Log.w("SoundMeter", "Voice audio analysis unavailable", e) }
            catch (e: LinkageError) { android.util.Log.w("SoundMeter", "Audio runtime unavailable", e) }
            finally { latest = null }
        }
    }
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
        if (fromVoice) worker?.interrupt()
        latest = null
    }
}
