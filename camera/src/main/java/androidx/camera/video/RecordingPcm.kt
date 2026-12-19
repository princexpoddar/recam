@file:Suppress("RestrictedApi")

package androidx.camera.video

import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.video.internal.encoder.AudioEncoderConfig
import androidx.camera.video.internal.encoder.Encoder
import androidx.camera.video.internal.encoder.InputBuffer
import androidx.arch.core.util.Function
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor

/** CameraX 1.5 adapter. Tap PCM before AAC encoding so speech and the video use one microphone. */
internal fun Recorder.Builder.observeRecordingAudio(
    sink: () -> ((ByteBuffer, Int, Int) -> Unit)?
): Recorder.Builder = setAudioEncoderFactory { executor, config, source ->
    val encoder = Recorder.DEFAULT_ENCODER_FACTORY.createEncoder(executor, config, source)
    val input = encoder.input
    if (config !is AudioEncoderConfig || input !is Encoder.ByteBufferInput) return@setAudioEncoderFactory encoder
    val observed = object : Encoder.ByteBufferInput by input {
        override fun acquireBuffer() = Futures.transform(input.acquireBuffer(), Function<InputBuffer, InputBuffer> { buffer ->
            object : InputBuffer by buffer {
                override fun submit(): Boolean {
                    sink()?.let { read ->
                        val pcm = buffer.byteBuffer.asReadOnlyBuffer().order(ByteOrder.nativeOrder())
                        if (pcm.hasRemaining()) read(pcm, config.captureSampleRate, config.channelCount)
                    }
                    return buffer.submit()
                }
            }
        }, Executor { it.run() })
    }
    object : Encoder by encoder {
        override fun getInput(): Encoder.EncoderInput = observed
    }
}
