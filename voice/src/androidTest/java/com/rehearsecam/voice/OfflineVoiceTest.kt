package com.rehearsecam.voice

import android.Manifest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class OfflineVoiceTest {
    @get:Rule val microphonePermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
    private val device = InstrumentationRegistry.getInstrumentation()
    private val app = device.targetContext
    private fun onUi(action: () -> Unit) = device.runOnMainSync(action)

    // 16 kHz mono PCM from eSpeak NG and Windows SAPI. No runtime speech service or network.
    private fun checkPhrase(locale: Locale, file: String, held: Boolean, expected: String) {
        val command = device.context.assets.open(file).use { it.readBytes() }
        // Background speech, a pause, then the command. Only the command should be dispatched.
        val pcm = if (held) command else device.context.assets.open("conversation-en.pcm").use { it.readBytes() } +
            ByteArray(64_000) + command
        val exhausted = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val results = LinkedBlockingQueue<Pair<String,Boolean>>()
        val errors = LinkedBlockingQueue<String>()
        val input = OnDeviceInput(app, { words, button -> results.add(words to button) }, { errors.add(it) }, {}, { _, _ -> }) {
            val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            object : SpeechAudio {
                override fun read(buffer: ShortArray): Int {
                    buffer.fill(0)
                    val count = minOf(samples.remaining(), buffer.size)
                    samples.get(buffer, 0, count)
                    if (count == 0) { exhausted.countDown(); Thread.sleep(5) }
                    return buffer.size
                }
                override fun close() = stopped.countDown()
            }
        }
        try {
            onUi { if (held) input.start(locale) else input.handsFree(locale) }
            assertTrue("No audio read: $errors", exhausted.await(90, TimeUnit.SECONDS))
            if (held) onUi { input.release() }
            val result = results.poll(30, TimeUnit.SECONDS)
            assertEquals("Decoder messages: $errors", expected to held, result)
            onUi { input.pause() }
            assertTrue(stopped.await(5, TimeUnit.SECONDS))
            assertTrue(results.isEmpty())
        } finally { onUi { input.close() } }
    }

    @Test fun englishHandsFree() = checkPhrase(Locale.ENGLISH, "photos-david-en.pcm", false, "take three photos")
    @Test fun englishCommandAfterUnrelatedSpeech() = checkPhrase(Locale.ENGLISH, "photos-en.pcm", false, "take three photos")
    @Test fun hindiPushToTalk() = checkPhrase(Locale.forLanguageTag("hi-IN"), "again-hi.pcm", true, "फिर से")

    @Test fun openRealMicrophoneAndCancelWithoutDeliveringSpeech() {
        val ready = CountDownLatch(1)
        val results = LinkedBlockingQueue<String>()
        val errors = LinkedBlockingQueue<String>()
        val input = OnDeviceInput(app, { words, _ -> results.add(words) }, { errors.add(it) },
            { if (it == VoiceState.LISTENING) ready.countDown() })
        try {
            onUi { input.handsFree(Locale.ENGLISH) }
            assertTrue("No microphone: $errors", ready.await(90, TimeUnit.SECONDS))
            onUi { input.start(Locale.ENGLISH); input.pause() }
            assertTrue(results.isEmpty())
        } finally { onUi { input.close() } }
    }
}
