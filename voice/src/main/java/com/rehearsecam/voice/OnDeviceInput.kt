package com.rehearsecam.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.rehearsecam.grammar.Grammar
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.util.Locale
import java.util.concurrent.Executors

enum class VoiceState { IDLE, PREPARING, LISTENING, FAILED }

internal interface SpeechAudio : AutoCloseable {
    fun read(samples: ShortArray): Int
}

private const val SAMPLE_RATE = 16_000

@SuppressLint("MissingPermission") // The caller verifies RECORD_AUDIO before opening the microphone.
private fun microphone(): SpeechAudio {
    val channel = AudioFormat.CHANNEL_IN_MONO
    val format = AudioFormat.ENCODING_PCM_16BIT
    val bytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, format)
    check(bytes > 0) { "Microphone does not support 16 kHz audio" }
    val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, channel, format,
        maxOf(bytes, SAMPLE_RATE / 2))
    try {
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone is busy" }
    } catch (failure: Exception) {
        recorder.release()
        throw failure
    }
    return object : SpeechAudio {
        override fun read(samples: ShortArray) = recorder.read(samples, 0, samples.size)
        override fun close() = recorder.release()
    }
}

/** Offline English and Hindi dictation. Only the caller's command grammar can act on hands-free text. */
class OnDeviceInput internal constructor(
    context: Context,
    private val text: (String, Boolean) -> Unit,
    private val status: (String) -> Unit,
    private val state: (VoiceState) -> Unit,
    private val samplesRead: (ShortArray, Int) -> Unit,
    private val openAudio: () -> SpeechAudio
) : AutoCloseable {
    constructor(context: Context, text: (String, Boolean) -> Unit, status: (String) -> Unit,
        state: (VoiceState) -> Unit, samplesRead: (ShortArray, Int) -> Unit = { _, _ -> }) :
        this(context, text, status, state, samplesRead, ::microphone)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var always: Locale? = null
    private var current: Request? = null
    private var closed = false
    // Used only on the worker.
    private var model: Model? = null
    private var modelLanguage: String? = null

    private class Request(val locale: Locale, val held: Boolean, val recording: RecordingSpeech? = null) {
        @Volatile var cancelled = false
        @Volatile var released = false
    }

    fun start(language: Locale) {
        if (current?.held == true && current?.released == false) return
        listen(language, true)
    }

    fun release() { current?.takeIf { it.held }?.released = true }

    fun handsFree(language: Locale?, recording: RecordingSpeech? = null) {
        always = language
        if (current?.held == true) return
        if (language == null) cancel()
        else if (current?.locale != language || current?.recording !== recording) listen(language, false, recording)
    }

    /** Release both input modes on background, countdown or capture. Drop any pending commands. */
    fun pause() {
        always = null
        cancel()
    }

    private fun cancel() {
        current?.cancelled = true
        current = null
        state(VoiceState.IDLE)
    }

    private fun listen(language: Locale, held: Boolean, recording: RecordingSpeech? = null) {
        if (closed) return
        current?.cancelled = true
        val request = Request(language, held, recording)
        current = request
        state(VoiceState.PREPARING)
        worker.execute {
            try {
                if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    throw SecurityException("Allow microphone access in Android settings to use voice commands.")
                if (!request.cancelled && !request.released) {
                    if (modelLanguage != language.language || model == null) {
                        model?.close()
                        model = null
                        model = loadSpeechModel(app, language)
                        modelLanguage = language.language
                    }
                    if (!request.cancelled && !request.released) {
                        if (recording == null) decode(request, requireNotNull(model))
                        else decodeTake(request, requireNotNull(model), recording)
                    }
                }
                main.post {
                    if (current === request) {
                        current = null
                        state(VoiceState.IDLE)
                        always?.let { listen(it, false) }
                    }
                }
            } catch (failure: Exception) {
                failed(request, failure)
            } catch (failure: LinkageError) {
                failed(request, failure)
            }
        }
    }

    private fun decodeTake(request: Request, model: Model, stream: RecordingSpeech) {
        var decoder: Recognizer? = null
        try {
            while (!request.cancelled) {
                val block = stream.next() ?: continue
                val recognizer = decoder ?: Recognizer(model, block.sampleRate.toFloat(),
                    JSONArray(Grammar.speechPhrases(request.locale.language)).toString()).also {
                    decoder = it
                    it.setEndpointerDelays(1f, .4f, 8f)
                    main.post { if (current === request) state(VoiceState.LISTENING) }
                }
                if (recognizer.acceptWaveForm(block.mono, block.mono.size)) {
                    val words = JSONObject(recognizer.result).optString("text").trim()
                    if (Grammar.parse(words) == com.rehearsecam.contracts.Command.Stop) {
                        main.post { if (current === request) text(words, false) }
                    }
                }
            }
        } finally { decoder?.close() }
    }

    private fun decode(request: Request, model: Model) {
        val rate = SAMPLE_RATE.toFloat()
        val recognizer = if (request.held) Recognizer(model, rate) else
            Recognizer(model, rate, JSONArray(Grammar.speechPhrases(request.locale.language)).toString())
        recognizer.use { decoder ->
            // End an unknown utterance after a short pause so it cannot swallow the next command.
            if (!request.held) decoder.setEndpointerDelays(1.0f, 0.4f, 8f)
            if (request.cancelled || request.released) return
            openAudio().use { audio ->
                main.post { if (current === request) state(VoiceState.LISTENING) }
                val buffer = ShortArray(SAMPLE_RATE / 10)
                val phrases = mutableListOf<String>()
                fun deliver(json: String) {
                    val words = JSONObject(json).optString("text").trim()
                    if (words.isEmpty() || (!request.held && "[unk]" in words)) return
                    if (request.held) phrases.add(words)
                    else main.post { if (current === request) text(words, false) }
                }
                while (!request.cancelled && !request.released) {
                    val count = audio.read(buffer)
                    check(count >= 0) { "Microphone read failed ($count)" }
                    if (count > 0) {
                        samplesRead(buffer, count)
                        if (decoder.acceptWaveForm(buffer, count)) deliver(decoder.result)
                    }
                }
                if (!request.cancelled && request.held) {
                    deliver(decoder.finalResult)
                    val words = phrases.joinToString(" ")
                    main.post { if (current === request) {
                        if (words.isNotEmpty()) text(words, true) else status("Didn't catch that")
                    } }
                }
            }
        }
    }

    private fun failed(request: Request, failure: Throwable) = main.post {
        if (current === request) {
            current = null
            state(VoiceState.FAILED)
            android.util.Log.w("SolakeVoice", "Offline speech failed", failure)
            status(if (failure is SecurityException) "Allow microphone access in Android settings."
                else "Could not start offline voice. Check free storage and microphone access, then try again.")
        }
    }

    override fun close() {
        closed = true
        pause()
        worker.execute { model?.close(); model = null }
    }

    private companion object {
        // Old sessions drain before a new panel or language can open a second microphone or model.
        val worker = Executors.newSingleThreadExecutor()
    }
}
