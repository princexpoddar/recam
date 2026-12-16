package com.rehearsecam.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.*
import java.util.Locale

/**
 * Offline speech input in two modes. Push-to-talk ([start]/[release]) delivers what was said with `held = true`.
 * Hands-free ([handsFree]) keeps a recognition session open, restarting it after every result, silence or timeout,
 * and delivers with `held = false` so the caller can accept only short grammar commands from it.
 */
class OnDeviceInput(private val context: Context, private val text: (String, Boolean) -> Unit,
    private val status: (String) -> Unit) : RecognitionListener, AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var held = false
    private var always: Locale? = null
    private val resume = Runnable { always?.let { if (!listening) listen(it) } }

    /** Push-to-talk: interrupts any hands-free session and listens until [release]. */
    fun start(language: Locale) {
        handler.removeCallbacks(resume)
        if (listening && held) return
        if (listening) { recognizer?.cancel(); listening = false }
        held = true
        if (!listen(language)) held = false
    }
    fun release() { if (listening && held) recognizer?.stopListening() }

    /** Keep listening for commands in [language]; null turns hands-free listening off. */
    fun handsFree(language: Locale?) {
        always = language
        handler.removeCallbacks(resume)
        if (language == null) { if (listening && !held) { recognizer?.cancel(); listening = false } }
        else if (!listening) listen(language)
    }

    private fun listen(language: Locale): Boolean {
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            always = null
            status("Offline recognizer unavailable. Type a command or use a gesture."); return false
        }
        return try {
            val speech = recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
                it.setRecognitionListener(this); recognizer = it
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            listening = true
            speech.startListening(intent)
            true
        } catch (e: RuntimeException) {
            listening = false
            status(e.message ?: "Microphone unavailable")
            resumeAfter(RETRY_MS)
            false
        }
    }
    private fun resumeAfter(ms: Long) {
        if (always == null) return
        handler.removeCallbacks(resume)
        handler.postDelayed(resume, ms)
    }
    override fun onResults(results: Bundle?) {
        listening = false
        val spoken = held
        held = false
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { text(it, spoken) }
        resumeAfter(RESTART_MS)
    }
    override fun onError(error: Int) {
        listening = false
        val spoken = held
        held = false
        when (error) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> {
                always = null
                status("Hands-free voice is unavailable (code $error). Hold a volume button to speak.")
            }
            // Silence and no match are the normal end of a hands-free window: start the next one quietly.
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                if (spoken) status("Didn't catch that") else resumeAfter(RESTART_MS)
            SpeechRecognizer.ERROR_CLIENT -> resumeAfter(RESTART_MS)
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> resumeAfter(RETRY_MS)
            else -> {
                if (spoken || always == null) status("Offline speech input failed (code $error)")
                resumeAfter(RETRY_MS)
            }
        }
        if (spoken) resumeAfter(RESTART_MS)
    }
    override fun onReadyForSpeech(params: Bundle?) { if (held) status("Listening") }
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
    override fun close() {
        handler.removeCallbacksAndMessages(null)
        always = null
        recognizer?.destroy(); recognizer = null; listening = false; held = false
    }

    private companion object {
        const val RESTART_MS = 250L
        const val RETRY_MS = 1500L
        // SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED / ERROR_LANGUAGE_UNAVAILABLE (API 31).
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
