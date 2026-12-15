package com.rehearsecam.perception

import android.content.Context
import android.media.*
import android.net.Uri
import com.rehearsecam.contracts.AudioObs
import kotlinx.coroutines.*
import java.nio.ByteOrder

/** Analyse the saved audio track without competing with CameraX for the microphone. Keys are media times in ms. */
suspend fun recordedSound(context: Context, uri: Uri): java.util.NavigableMap<Long,AudioObs> = withContext(Dispatchers.IO) {
    val result=java.util.TreeMap<Long,AudioObs>()
    val extractor=MediaExtractor()
    try {
        extractor.setDataSource(context,uri,null)
        val track=(0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        } ?: return@withContext result
        extractor.selectTrack(track)
        val format=extractor.getTrackFormat(track)
        val codec=MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            codec.configure(format,null,null,0)
            codec.start()
            YamNet(context).use { model ->
                val info=MediaCodec.BufferInfo()
                var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var floats=false
                var samples=FloatArray(rate)
                var offset=0
                var start=0L
                var inputDone=false
                var outputDone=false
                fun classify(count: Int) {
                    val window=if (count==samples.size) samples else samples.copyOf(count)
                    result[start]=model.classify(window,rate)
                }
                while (!outputDone) {
                    ensureActive()
                    if (!inputDone) {
                        val index=codec.dequeueInputBuffer(10000)
                        if (index>=0) {
                            val input=requireNotNull(codec.getInputBuffer(index))
                            val n=extractor.readSampleData(input,0)
                            inputDone=n<0
                            codec.queueInputBuffer(index,0,maxOf(0,n),if (inputDone) 0 else extractor.sampleTime,
                                if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                            if (!inputDone) extractor.advance()
                        }
                    }
                    val index=codec.dequeueOutputBuffer(info,10000)
                    if (index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val out=codec.outputFormat
                        rate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floats=out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_FLOAT
                        samples=FloatArray(rate); offset=0
                    } else if (index>=0) {
                        try {
                            val buffer=requireNotNull(codec.getOutputBuffer(index)).order(ByteOrder.nativeOrder())
                            buffer.position(info.offset); buffer.limit(info.offset+info.size)
                            val frames=buffer.remaining()/((if (floats) 4 else 2)*channels)
                            for (i in 0 until frames) {
                                if (offset==0) start=info.presentationTimeUs/1000+i*1000L/rate
                                var mono=0f
                                repeat(channels) { mono+=if (floats) buffer.float else buffer.short/32768f }
                                samples[offset++]=mono/channels
                                if (offset==samples.size) { classify(offset); offset=0 }
                            }
                            outputDone=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        } finally { codec.releaseOutputBuffer(index,false) }
                    }
                }
                if (offset>0) classify(offset)
            }
        } finally { codec.release() }
    } finally { extractor.release() }
    result
}
