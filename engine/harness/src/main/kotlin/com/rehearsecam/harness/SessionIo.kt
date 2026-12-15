package com.rehearsecam.harness

import com.rehearsecam.contracts.ContractJson
import com.rehearsecam.contracts.FrameObs
import java.io.File

/** Reads and writes FrameObs sessions as JSON Lines, always through ContractJson (the shared format). */
object SessionIo {
    fun read(file: File): List<FrameObs> =
        file.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.map { ContractJson.decodeFrame(it) }.toList()
        }

    fun write(file: File, frames: List<FrameObs>) {
        file.parentFile?.mkdirs()
        file.bufferedWriter().use { w ->
            for (f in frames) {
                w.write(ContractJson.encodeFrame(f))
                w.newLine()
            }
        }
    }
}
