package com.rehearsecam.director

import android.content.Context
import android.os.SystemClock
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Model, keyframe and transcript stay on the phone. The SDK and all native handles share one worker. */
class LocalDirector(context: Context) : AutoCloseable {
    private val model = File(context.getExternalFilesDir(null),"director.litertlm")
    private val cache = context.cacheDir.absolutePath
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    @Volatile private var conversation: Conversation? = null
    private var engine: Engine? = null
    private var lastTurn = -3000L
    // LiteRT-LM 0.13.1 executes AVX in its x86_64 JNI library initializer, before Kotlin can catch an error.
    private val nativeSupported = when (android.os.Build.SUPPORTED_ABIS.firstOrNull()) {
        "arm64-v8a" -> true
        "x86_64" -> runCatching {
            File("/proc/cpuinfo").useLines { lines -> lines.firstOrNull { it.startsWith("flags") }
                ?.substringAfter(':')?.split(Regex("\\s+"))?.contains("avx") == true }
        }.getOrDefault(false)
        else -> false
    }
    private val condition = kotlinx.coroutines.flow.MutableStateFlow(when {
        !model.isFile -> ""
        !nativeSupported -> "Local model unavailable on this CPU. Voice shortcuts are ready."
        else -> "Loading local director…"
    })
    val status: kotlinx.coroutines.flow.StateFlow<String> get() = condition
    val available get() = model.isFile && nativeSupported
    @Volatile private var hot = false
    private var lastThermal: Boolean? = null
    fun thermal(severe: Boolean) {
        if (lastThermal == severe) return
        lastThermal = severe
        hot = severe
        if (!available) return
        if (severe) {
            condition.value = "Local director paused while the phone cools"
            conversation?.cancelProcess()
            worker.execute { engine?.close(); engine = null }
        } else prepare()
    }
    fun prepare() {
        if (!available) return
        worker.execute {
            try {
                if (hot || engine != null) return@execute
                val e = Engine(EngineConfig(modelPath=model.absolutePath, backend=Backend.CPU(),
                    visionBackend=Backend.CPU(),maxNumTokens=4096,cacheDir=cache))
                try { e.initialize(); engine=e; condition.value="Local director ready" } catch (t: Throwable) { e.close(); throw t }
            } catch (e: Exception) { condition.value="Local model unavailable. Voice shortcuts still work."; android.util.Log.w("Director","Model could not be opened",e) }
            catch (e: LinkageError) { condition.value="Local runtime unavailable. Voice shortcuts still work."; android.util.Log.w("Director","Runtime unavailable",e) }
        }
    }
    suspend fun turn(prompt: String, jpeg: ByteArray? = null): String? {
        val now = SystemClock.elapsedRealtime()
        if (hot || condition.value != "Local director ready" || now-lastTurn < 3000 || !busy.compareAndSet(false,true)) return null
        lastTurn = now
        return withTimeoutOrNull(8000) {
            suspendCancellableCoroutine { result ->
                result.invokeOnCancellation { conversation?.cancelProcess() }
                worker.execute {
                    try {
                        val reply = engine?.createConversation(ConversationConfig(samplerConfig = SamplerConfig(1,1.0,0.1,1)))?.use { c ->
                            conversation=c
                            if (!result.isActive) return@use null
                            val content = buildList<Content> {
                                jpeg?.let { add(Content.ImageBytes(it)) }
                                add(Content.Text(prompt))
                            }
                            c.sendMessage(Contents.of(content)).contents.contents.filterIsInstance<Content.Text>()
                                .joinToString("") { it.text }
                        }
                        if (result.isActive) result.resume(reply)
                    } catch (e: Exception) { if (result.isActive) result.resume(null) }
                    finally {
                        android.util.Log.i("RehearseCamMetrics","director_turn_ms=${SystemClock.elapsedRealtime()-now}")
                        conversation=null
                        busy.set(false)
                    }
                }
            }
        }
    }
    override fun close() {
        conversation?.cancelProcess()
        worker.execute { engine?.close() }
        worker.shutdown()
    }
}
