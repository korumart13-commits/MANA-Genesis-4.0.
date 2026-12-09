package com.mana.launcher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeLocalInferenceRuntimeTest {
    private class FakeRuntime(
        private val label: String,
        private val events: MutableList<String>
    ) : LocalInferenceRuntime {
        private var ready = false
        var unloadFailuresRemaining = 0
        override fun isReady(): Boolean = ready
        override fun modelName(): String? = if (ready) label else null

        override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
            events += "load:$label"
            ready = true
            callback(Result.success(label))
        }

        override fun generate(
            prompt: String,
            onChunk: (String) -> Unit,
            callback: (Result<Unit>) -> Unit
        ): LocalInferenceCancellation {
            events += "generate:$label"
            onChunk("$label:$prompt")
            callback(Result.success(Unit))
            return LocalInferenceCancellation()
        }

        override fun unload(callback: (Result<Unit>) -> Unit) {
            events += "unload:$label"
            if (unloadFailuresRemaining > 0) {
                unloadFailuresRemaining -= 1
                callback(Result.failure(IllegalStateException("native unload failed: $label")))
            } else {
                ready = false
                callback(Result.success(Unit))
            }
        }

        override fun shutdown() {
            events += "shutdown:$label"
            ready = false
        }
    }

    @Test
    fun switchesModelBackendOnlyAfterPreviousBackendHasUnloaded() {
        val events = mutableListOf<String>()
        val lite = FakeRuntime("LiteRT-LM", events)
        val llama = FakeRuntime("llama.cpp", events)
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val liteFile = File("gemma.litertlm")
        val ggufFile = File("qwen.gguf")

        runtime.load(liteFile) { assertTrue(it.isSuccess) }
        assertTrue(runtime.isReady())
        assertEquals("LiteRT-LM", runtime.modelName())

        runtime.load(ggufFile) { assertTrue(it.isSuccess) }

        assertEquals(
            listOf("load:LiteRT-LM", "unload:LiteRT-LM", "load:llama.cpp"),
            events
        )
        assertTrue(runtime.isReady())
        assertEquals("llama.cpp", runtime.modelName())

        val output = mutableListOf<String>()
        runtime.generate("hello", output::add) { assertTrue(it.isSuccess) }
        assertEquals(listOf("llama.cpp:hello"), output)
        assertEquals("generate:llama.cpp", events.last())
    }

    @Test
    fun unsupportedFormatIsRejectedWithoutChangingActiveBackend() {
        val events = mutableListOf<String>()
        val lite = FakeRuntime("LiteRT-LM", events)
        val llama = FakeRuntime("llama.cpp", events)
        val runtime = CompositeLocalInferenceRuntime(lite, llama)

        runtime.load(File("good.gguf")) { assertTrue(it.isSuccess) }
        runtime.load(File("weights.bin")) { assertTrue(it.isFailure) }

        assertTrue(runtime.isReady())
        assertEquals("llama.cpp", runtime.modelName())
        assertEquals(listOf("load:llama.cpp"), events)
    }

    @Test
    fun unloadingReleasesBothBackendsAndClearsActiveSelection() {
        val events = mutableListOf<String>()
        val lite = FakeRuntime("LiteRT-LM", events)
        val llama = FakeRuntime("llama.cpp", events)
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        runtime.load(File("gemma.litertlm")) { assertTrue(it.isSuccess) }

        runtime.unload { assertTrue(it.isSuccess) }

        assertFalse(runtime.isReady())
        assertEquals(null, runtime.modelName())
        assertEquals(
            listOf("load:LiteRT-LM", "unload:LiteRT-LM", "unload:llama.cpp"),
            events
        )
    }

    @Test
    fun shutdownClosesBothBackends() {
        val events = mutableListOf<String>()
        val runtime = CompositeLocalInferenceRuntime(
            FakeRuntime("LiteRT-LM", events),
            FakeRuntime("llama.cpp", events)
        )

        runtime.shutdown()

        assertEquals(listOf("shutdown:LiteRT-LM", "shutdown:llama.cpp"), events)
    }
    @Test
    fun failedBackendUnloadIsRetriedBeforeSwitchingToAnotherBackend() {
        val events = mutableListOf<String>()
        val lite = FakeRuntime("LiteRT-LM", events).apply { unloadFailuresRemaining = 1 }
        val llama = FakeRuntime("llama.cpp", events)
        val runtime = CompositeLocalInferenceRuntime(lite, llama)

        runtime.load(File("gemma.litertlm")) { assertTrue(it.isSuccess) }
        runtime.load(File("qwen.gguf")) { assertTrue(it.isFailure) }
        assertTrue(lite.isReady())
        assertFalse(runtime.isReady())

        runtime.load(File("qwen.gguf")) { assertTrue(it.isSuccess) }
        assertFalse(lite.isReady())
        assertTrue(runtime.isReady())
        assertEquals("llama.cpp", runtime.modelName())
        assertEquals(
            listOf(
                "load:LiteRT-LM",
                "unload:LiteRT-LM",
                "unload:LiteRT-LM",
                "load:llama.cpp"
            ),
            events
        )
    }

}
