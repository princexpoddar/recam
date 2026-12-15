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
    private val condition = kotlinx.coroutines.flow.MutableStateFlow(if (model.isFile) "Loading local director…" else "")
    val status: kotlinx.coroutines.flow.StateFlow<String> get() = condition
    val available get() = model.isFile
    fun prepare() {
        if (!available) return
        worker.execute {
            try {
                val e = Engine(EngineConfig(modelPath=model.absolutePath, backend=Backend.CPU(),
                    visionBackend=Backend.CPU(),maxNumTokens=4096,cacheDir=cache))
                try { e.initialize(); engine=e; condition.value="Local director ready" } catch (t: Throwable) { e.close(); throw t }
            } catch (e: Exception) { condition.value="Local model unavailable. Voice shortcuts still work."; android.util.Log.w("Director","Model could not be opened",e) }
            catch (e: LinkageError) { condition.value="Local runtime unavailable. Voice shortcuts still work."; android.util.Log.w("Director","Runtime unavailable",e) }
        }
    }
    suspend fun turn(prompt: String, jpeg: ByteArray? = null): String? {
        val now = SystemClock.elapsedRealtime()
        if (condition.value != "Local director ready" || now-lastTurn < 3000 || !busy.compareAndSet(false,true)) return null
        lastTurn = now
        return withTimeoutOrNull(8000) {
            suspendCancellableCoroutine { result ->
                result.invokeOnCancellation { conversation?.cancelProcess() }
                worker.execute {
                    try {
                        val reply = engine?.createConversation()?.use { c ->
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
                    finally { conversation=null; busy.set(false) }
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
