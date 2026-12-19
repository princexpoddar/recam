package com.rehearsecam.voice

import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Short, bounded handoff from the encoder to the speech worker. Never stalls a recording. */
class RecordingSpeech {
    internal data class Block(val mono: ShortArray, val sampleRate: Int)
    private val queue = ArrayBlockingQueue<Block>(24)

    fun accept(pcm: ByteBuffer, sampleRate: Int, channels: Int) {
        if (channels < 1 || sampleRate <= 0) return
        val samples = pcm.asShortBuffer()
        val mono = ShortArray(samples.remaining() / channels) {
            var sum = 0
            repeat(channels) { sum += samples.get().toInt() }
            (sum / channels).toShort()
        }
        if (mono.isEmpty()) return
        val block = Block(mono, sampleRate)
        if (!queue.offer(block)) {
            queue.poll()
            queue.offer(block)
        }
    }

    internal fun next() = queue.poll(100, TimeUnit.MILLISECONDS)
}
