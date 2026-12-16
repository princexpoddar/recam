package com.rehearsecam.voice

import android.content.Context
import org.vosk.Model
import java.io.File
import java.util.Locale

/** Called on the serial speech worker. Publish only fully extracted, versioned models. */
internal fun loadSpeechModel(context: Context, locale: Locale): Model {
    val name = when (locale.language) {
        "hi" -> "vosk-model-small-hi-0.22"
        "en" -> "vosk-model-small-en-us-0.15"
        else -> error("Unsupported voice language: ${locale.displayLanguage}")
    }
    val root = File(context.noBackupFilesDir, "speech").apply { mkdirs() }
    val ready = File(root, name)
    if (!ready.isDirectory) {
        val stage = File(root, "$name.partial")
        stage.deleteRecursively()
        check(stage.mkdirs())
        try {
            fun copyAsset(path: String, target: File) {
                val children = context.assets.list(path).orEmpty()
                if (children.isEmpty()) {
                    context.assets.open(path, android.content.res.AssetManager.ACCESS_STREAMING).use { input ->
                        target.outputStream().use { input.copyTo(it, 128 * 1024) }
                    }
                } else {
                    target.mkdirs()
                    children.forEach { child -> copyAsset("$path/$child", File(target, child)) }
                }
            }
            copyAsset("speech/$name", stage)
            check(stage.renameTo(ready)) { "Could not install offline voice files" }
        } finally {
            if (stage.exists()) stage.deleteRecursively()
        }
    }
    return Model(ready.absolutePath)
}
