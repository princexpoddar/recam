package com.rehearsecam.perception

import android.content.Context
import com.rehearsecam.contracts.AudioObs
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.*

/** The audio interpreter is independent of MediaPipe's native vision graph registry. */
internal class YamNet(context: Context) : AutoCloseable {
    private val model = context.assets.openFd("yamnet.task").use { fd ->
        FileInputStream(fd.fileDescriptor).channel.use { it.map(FileChannel.MapMode.READ_ONLY,fd.startOffset,fd.declaredLength) }
    }
    private val interpreter = Interpreter(model,Interpreter.Options().setNumThreads(1).setUseXNNPACK(false))
    private val labels = context.assets.open("yamnet.labels").bufferedReader().use { it.readLines() }
    private fun buffer(n: Int) = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
    private val input = buffer(interpreter.getInputTensor(0).numBytes())
    private val output = buffer(interpreter.getOutputTensor(0).numBytes())
    init { require(output.capacity()==labels.size*4) }

    fun classify(samples: FloatArray, sourceRate: Int): AudioObs {
        input.clear()
        repeat(input.capacity()/4) { i ->
            val position=i.toDouble()*sourceRate/16000
            val j=position.toInt()
            val a=samples.getOrElse(j) { 0f }
            val b=samples.getOrElse(j+1) { a }
            input.putFloat(a+(b-a)*(position-j).toFloat())
        }
        input.rewind(); output.clear()
        interpreter.run(input,output)
        output.rewind()
        val scores=FloatArray(labels.size) { output.float }
        val top=scores.indices.sortedByDescending { scores[it] }.take(5).associate { labels[it] to scores[it] }
        val rms=sqrt(samples.sumOf { it.toDouble()*it }/samples.size)
        return AudioObs((20*log10(rms.coerceAtLeast(.000001))).toFloat(),
            samples.count { abs(it)>=.99f }.toFloat()/samples.size,top)
    }
    override fun close() = interpreter.close()
}
