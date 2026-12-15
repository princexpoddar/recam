package com.rehearsecam.voice

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.rehearsecam.contracts.*
import java.util.Locale

/** All queue mutations run on the main thread. Late completion from interrupted speech is ignored. */
class VoiceOutput(context: Context, private val torch: (Boolean) -> Unit) : AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull()
    private val queue = SpeechQueue()
    private var ready = false
    private var closed = false
    private var generation = 0L
    private var lang = Lang.EN
    private val queuedAt = mutableMapOf<Utterance, Long>()
    private var speakingSince = 0L
    private val tts = TextToSpeech(context.applicationContext) { status ->
        handler.post { if (!closed && status == TextToSpeech.SUCCESS) { ready = true; language(lang); pump() } }
    }
    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { handler.post {
                if (!closed && id == generation.toString()) android.util.Log.i("RehearseCamMetrics",
                    "instruction_latency_ms=${SystemClock.elapsedRealtime()-speakingSince}")
            } }
            override fun onDone(id: String?) = complete(id)
            @Deprecated("Required by Android") override fun onError(id: String?) = complete(id)
        })
    }
    private fun complete(id: String?) { handler.post {
        if (!closed && id == generation.toString()) { queue.done(); pump() }
    } }
    fun language(value: Lang) {
        lang = value
        if (ready) tts.language = if (value == Lang.HI) Locale.forLanguageTag("hi-IN") else Locale.ENGLISH
    }
    fun speak(item: Utterance) {
        if (closed) return
        queuedAt[item] = SystemClock.elapsedRealtime()
        if (queue.offer(item, SystemClock.elapsedRealtime())) { generation++; tts.stop() }
        pump()
    }
    private fun pump() {
        if (!ready || closed) return
        val item = queue.next(SystemClock.elapsedRealtime()) ?: return
        speakingSince = queuedAt.remove(item) ?: SystemClock.elapsedRealtime()
        queuedAt.entries.removeAll { SystemClock.elapsedRealtime()-it.value > 60_000 }
        if (tts.speak(item.text, TextToSpeech.QUEUE_FLUSH, null, (++generation).toString()) == TextToSpeech.ERROR) {
            queue.done()
        }
    }
    fun quiet() { generation++; queue.clear(); tts.stop() }
    fun cue(critical: Boolean, visual: Boolean, sound: Boolean) {
        if (sound) tone?.startTone(if (critical) ToneGenerator.TONE_PROP_NACK else ToneGenerator.TONE_PROP_ACK, 100)
        val pattern = if (critical) longArrayOf(0,120,80,120) else longArrayOf(0,60)
        vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        if (visual) { torch(true); handler.postDelayed({ if (!closed) torch(false) }, 120) }
    }
    override fun close() {
        if (closed) return
        closed = true; handler.removeCallbacksAndMessages(null)
        quiet(); tts.shutdown(); tone?.release(); vibrator.cancel()
    }
}
