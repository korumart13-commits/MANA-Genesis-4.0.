package com.mana.launcher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeLocalInferenceRuntimeRaceTest {
    private class DeferredRuntime(private val label: String) : LocalInferenceRuntime {
        var ready = false
        var pendingLoad: ((Result<String>) -> Unit)? = null
        val events = mutableListOf<String>()

        override fun isReady(): Boolean = ready
        override fun modelName(): String? = if (ready) label else null

        override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
            events += "load"
            pendingLoad = callback
        }

        fun finishLoad() {
            val callback = checkNotNull(pendingLoad)
            pendingLoad = null
            ready = true
            callback(Result.success(label))
        }

        override fun generate(
            prompt: String,
            onChunk: (String) -> Unit,
            callback: (Result<Unit>) -> Unit
        ): LocalInferenceCancellation = LocalInferenceCancellation()

        override fun unload(callback: (Result<Unit>) -> Unit) {
            events += "unload"
            ready = false
            callback(Result.success(Unit))
        }

        override fun shutdown() {
            ready = false
            events += "shutdown"
        }
    }

    @Test
    fun staleLoadCompletionCannotReplaceNewerBackendSelection() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val liteResults = mutableListOf<Result<String>>()
        val llamaResults = mutableListOf<Result<String>>()

        runtime.load(File("gemma.litertlm"), liteResults::add)
        runtime.load(File("qwen.gguf"), llamaResults::add)

        // Complete the older load after the newer operation has already started.
        lite.finishLoad()
        assertFalse(runtime.isReady())
        assertEquals(null, runtime.modelName())

        llama.finishLoad()
        assertTrue(runtime.isReady())
        assertEquals("llama.cpp", runtime.modelName())
        assertEquals(1, liteResults.size)
        assertTrue(liteResults.single().isFailure)
        assertEquals("llama.cpp", llamaResults.single().getOrThrow())
    }

    @Test
    fun shutdownInvalidatesPendingLoadCompletion() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val results = mutableListOf<Result<String>>()

        runtime.load(File("gemma.litertlm"), results::add)
        runtime.shutdown()
        lite.finishLoad()

        assertFalse(runtime.isReady())
        assertEquals(null, runtime.modelName())
        assertEquals(1, results.size)
        assertTrue(results.single().isFailure)
    }
}
