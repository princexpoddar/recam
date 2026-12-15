package com.rehearsecam.director

import android.content.Context

/** Build with -PdirectorLlm=false to omit the native inference runtime. */
class LocalDirector(context: Context) : AutoCloseable {
    val available = false
    fun prepare() = Unit
    suspend fun turn(prompt: String, jpeg: ByteArray? = null): String? = null
    override fun close() = Unit
}
