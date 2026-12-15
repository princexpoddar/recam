package com.rehearsecam.app

import androidx.test.platform.app.InstrumentationRegistry
import com.rehearsecam.director.LocalDirector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LocalDirectorTest {
    @Test fun incompatibleCpuKeepsTheOfflineFallback() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        LocalDirector(context).use { director ->
            assumeTrue(director.status.value.contains("unavailable on this CPU"))
            assertFalse(director.available)
            director.prepare()
            assertNull(director.turn("Make a cinematic shot"))
        }
    }

    /** Opt in by provisioning director.litertlm on a model-enabled build. */
    @Test fun provisionedModelRunsALocalTurn() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        LocalDirector(context).use { director ->
            assumeTrue("Provision Gemma E2B for the model acceptance test",director.available)
            director.prepare()
            val ready=withTimeout(180_000) { director.status.first { !it.startsWith("Loading") } }
            assertEquals("Local director ready",ready)
            val response=director.turn("Reply with the single word READY.")
            assertTrue("The local model must reply within its turn deadline",response?.contains("ready",ignoreCase=true)==true)
        }
    }
}
