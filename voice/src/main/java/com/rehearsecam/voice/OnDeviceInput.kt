package com.rehearsecam.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.*
import java.util.Locale

class OnDeviceInput(private val context: Context, private val text: (String) -> Unit,
    private val status: (String) -> Unit) : RecognitionListener, AutoCloseable {
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    fun start(language: Locale) {
        if (listening) return
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            status("Offline recognizer unavailable. Type a command or use a gesture."); return
        }
        try {
            val speech = recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
                it.setRecognitionListener(this); recognizer = it
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            listening = true
            speech.startListening(intent)
        } catch (e: RuntimeException) { listening = false; status(e.message ?: "Microphone unavailable") }
    }
    fun release() { if (listening) recognizer?.stopListening() }
    override fun onResults(results: Bundle?) {
        listening = false
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(text)
    }
    override fun onError(error: Int) { listening = false; status("Offline speech input failed (code $error)") }
    override fun onReadyForSpeech(params: Bundle?) { status("Listening") }
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
    override fun close() { recognizer?.destroy(); recognizer = null; listening = false }
}
