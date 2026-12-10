package com.mana.launcher

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeLocalInferenceRuntimeRaceTest {
    private class DeferredRuntime(private val label: String) : LocalInferenceRuntime {
        var ready = false
        var pendingLoad: ((Result<String>) -> Unit)? = null
        val events = mutableListOf<String>()
        var cancellationCalls = 0
        var pendingGenerationCallback: ((Result<Unit>) -> Unit)? = null
        var pendingChunk: ((String) -> Unit)? = null
        var blockGenerateStart = false
        val generateEntered = CountDownLatch(1)
        val allowGenerateReturn = CountDownLatch(1)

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
        ): LocalInferenceCancellation {
            pendingGenerationCallback = callback
            pendingChunk = onChunk
            if (blockGenerateStart) {
                generateEntered.countDown()
                check(allowGenerateReturn.await(5, TimeUnit.SECONDS))
            }
            return LocalInferenceCancellation().apply {
                attach { cancellationCalls += 1 }
            }
        }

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
    fun overlappingLoadsWaitForNativeCompletionAndUnloadBeforeSwitching() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val liteResults = mutableListOf<Result<String>>()
        val llamaResults = mutableListOf<Result<String>>()

        runtime.load(File("gemma.litertlm"), liteResults::add)
        runtime.load(File("qwen.gguf"), llamaResults::add)

        // The second operation must not unload a backend while its native load is pending.
        assertTrue(llama.events.isEmpty())
        lite.finishLoad()
        assertEquals(listOf("load", "unload"), lite.events)
        assertEquals(listOf("load"), llama.events)
        assertEquals("LiteRT-LM", liteResults.single().getOrThrow())

        llama.finishLoad()
        assertTrue(runtime.isReady())
        assertEquals("llama.cpp", runtime.modelName())
        assertFalse(lite.ready)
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

        assertFalse(lite.ready)
        assertFalse(runtime.isReady())
        assertEquals(null, runtime.modelName())
        assertEquals(1, results.size)
        assertTrue(results.single().isFailure)
    }
    @Test
    fun unloadWaitsForPendingNativeLoadBeforeReleasingBackends() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val loadResults = mutableListOf<Result<String>>()
        val unloadResults = mutableListOf<Result<Unit>>()

        runtime.load(File("gemma.litertlm"), loadResults::add)
        runtime.unload(unloadResults::add)

        assertEquals(listOf("load"), lite.events)
        assertTrue(llama.events.isEmpty())

        lite.finishLoad()

        assertEquals("LiteRT-LM", loadResults.single().getOrThrow())
        assertEquals(listOf("load", "unload"), lite.events)
        assertEquals(listOf("unload"), llama.events)
        assertFalse(runtime.isReady())
        assertTrue(unloadResults.single().isSuccess)
    }

    @Test
    fun unloadingCancelsActiveInferenceExactlyOnce() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)

        runtime.load(File("gemma.litertlm")) {}
        lite.finishLoad()
        runtime.generate("long request", {}, {})
        runtime.unload { assertTrue(it.isSuccess) }

        assertEquals(1, lite.cancellationCalls)
        assertFalse(runtime.isReady())
    }

    @Test
    fun duplicateNativeLoadCallbackCannotCompleteOrChangeSelectionTwice() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        val results = mutableListOf<Result<String>>()

        runtime.load(File("gemma.litertlm"), results::add)
        val nativeCallback = checkNotNull(lite.pendingLoad)
        lite.pendingLoad = null
        lite.ready = true
        nativeCallback(Result.success("LiteRT-LM"))
        nativeCallback(Result.failure(IllegalStateException("duplicate callback")))

        assertEquals(1, results.size)
        assertTrue(results.single().isSuccess)
        assertTrue(runtime.isReady())
        assertEquals("LiteRT-LM", runtime.modelName())
    }

    @Test
    fun switchingBackendCancelsActiveInferenceBeforeUnloadingOldModel() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)

        runtime.load(File("gemma.litertlm")) {}
        lite.finishLoad()
        runtime.generate("long request", {}, {})
        runtime.load(File("qwen.gguf")) {}

        assertEquals(1, lite.cancellationCalls)
        assertEquals(listOf("load", "unload"), lite.events)
        assertEquals(listOf("load"), llama.events)
    }

    @Test
    fun unloadWaitsUntilGenerationReturnsItsNativeCancellationHandle() {
        val lite = DeferredRuntime("LiteRT-LM").apply { blockGenerateStart = true }
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        runtime.load(File("gemma.litertlm")) {}
        lite.finishLoad()

        val generationThread = Thread {
            runtime.generate("request", {}, {})
        }
        generationThread.start()
        assertTrue(lite.generateEntered.await(5, TimeUnit.SECONDS))

        val unloadResults = mutableListOf<Result<Unit>>()
        runtime.unload(unloadResults::add)
        assertEquals(listOf("load"), lite.events)

        lite.allowGenerateReturn.countDown()
        generationThread.join(5_000)

        assertFalse(generationThread.isAlive)
        assertEquals(1, lite.cancellationCalls)
        assertEquals(listOf("load", "unload"), lite.events)
        assertTrue(unloadResults.single().isSuccess)
    }

    @Test
    fun shutdownWaitsForGenerationStartupToAttachCancellationHandle() {
        val lite = DeferredRuntime("LiteRT-LM").apply { blockGenerateStart = true }
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        runtime.load(File("gemma.litertlm")) {}
        lite.finishLoad()

        val generationThread = Thread {
            runtime.generate("request", {}, {})
        }
        generationThread.start()
        assertTrue(lite.generateEntered.await(5, TimeUnit.SECONDS))

        runtime.shutdown()
        assertEquals(listOf("load"), lite.events)

        lite.allowGenerateReturn.countDown()
        generationThread.join(5_000)

        assertFalse(generationThread.isAlive)
        assertEquals(1, lite.cancellationCalls)
        assertEquals(listOf("load", "shutdown"), lite.events)
        assertFalse(runtime.isReady())
    }

    @Test
    fun cancellationCompletesRequestAndIgnoresLateNativeSuccess() {
        val lite = DeferredRuntime("LiteRT-LM")
        val llama = DeferredRuntime("llama.cpp")
        val runtime = CompositeLocalInferenceRuntime(lite, llama)
        runtime.load(File("gemma.litertlm")) {}
        lite.finishLoad()

        val results = mutableListOf<Result<Unit>>()
        val chunks = mutableListOf<String>()
        runtime.generate("request", chunks::add, results::add)
        runtime.unload { assertTrue(it.isSuccess) }

        assertEquals(1, results.size)
        assertTrue(results.single().isFailure)
        lite.pendingChunk?.invoke("stale chunk")
        lite.pendingGenerationCallback?.invoke(Result.success(Unit))

        assertEquals(1, results.size)
        assertTrue(chunks.isEmpty())
    }

}
