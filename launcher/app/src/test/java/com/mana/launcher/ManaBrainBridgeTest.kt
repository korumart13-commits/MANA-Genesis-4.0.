package com.mana.launcher

import com.mana.brain.InferenceProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import kotlinx.coroutines.Job
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ManaBrainBridgeTest {
    private class InactiveRuntime : LocalInferenceRuntime {
        override fun isReady() = false
        override fun modelName(): String? = null
        override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
            callback(Result.failure(IllegalStateException("No model configured")))
        }
        override fun generate(
            prompt: String,
            onChunk: (String) -> Unit,
            callback: (Result<Unit>) -> Unit
        ): LocalInferenceCancellation = LocalInferenceCancellation()
        override fun shutdown() = Unit
    }

    @Test
    fun additionalLocalProvidersReceiveTheSharedManaPersona() = runBlocking {
        var capturedPrompt: String? = null
        val provider = object : InferenceProvider {
            override val id = "test-local-provider"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                capturedPrompt = prompt
                return "local test response"
            }
        }
        val bridge = ManaBrainBridge(InactiveRuntime(), emptyList(), listOf(provider))
        try {
            bridge.respondDetailed("Проверка локальной личности MANA")
        } finally {
            bridge.shutdown()
        }

        val prompt = capturedPrompt ?: error("Local provider did not receive a prompt")
        assertTrue(prompt.startsWith(ManaPersona.SYSTEM_PROMPT))
        assertTrue(prompt.contains("Запрос владельца:\nПроверка локальной личности MANA"))
    }
    @Test
    fun primaryLiteRtRuntimeIsPreferredOverOptionalLocalProviders() = runBlocking {
        var primaryCalled = false
        var optionalCalled = false
        val primary = object : LocalInferenceRuntime {
            override fun isReady() = true
            override fun modelName() = "Gemma 4 E2B LiteRT-LM"
            override fun load(modelFile: File, callback: (Result<String>) -> Unit) =
                callback(Result.failure(UnsupportedOperationException()))
            override fun generate(
                prompt: String,
                onChunk: (String) -> Unit,
                callback: (Result<Unit>) -> Unit
            ): LocalInferenceCancellation {
                primaryCalled = true
                onChunk("Gemma 4 primary answer")
                callback(Result.success(Unit))
                return LocalInferenceCancellation()
            }
            override fun shutdown() = Unit
        }
        val optional = object : InferenceProvider {
            override val id = "mana-llama-cpp-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                optionalCalled = true
                return "optional GGUF answer"
            }
        }
        val bridge = ManaBrainBridge(primary, emptyList(), listOf(optional))
        try {
            val response = bridge.respondDetailed("Проверь основной локальный движок")
            assertTrue(response.local)
            assertTrue(response.text.contains("Gemma 4 primary answer"))
            assertTrue(primaryCalled)
            assertFalse(optionalCalled)
        } finally {
            bridge.shutdown()
        }
    }

    @Test
    fun providerSpecificProbeUsesOnlyRequestedLocalProvider() = runBlocking {
        val calls = mutableListOf<String>()
        val llama = object : InferenceProvider {
            override val id = "mana-llama-cpp-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                calls += id
                assertTrue(prompt.startsWith(ManaPersona.SYSTEM_PROMPT))
                return "GGUF local response"
            }
        }
        val fallback = object : InferenceProvider {
            override val id = "dolphin-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                calls += id
                return "fallback response"
            }
        }
        val bridge = ManaBrainBridge(InactiveRuntime(), emptyList(), listOf(llama, fallback))
        try {
            assertTrue(bridge.probeLocalProvider("mana-llama-cpp-local", "probe").contains("GGUF"))
            assertTrue(calls == listOf("mana-llama-cpp-local"))
        } finally {
            bridge.shutdown()
        }
    }

    @Test
    fun providerSpecificProbeFailsClosedWithoutFallback() = runBlocking {
        var fallbackCalled = false
        val fallback = object : InferenceProvider {
            override val id = "dolphin-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                fallbackCalled = true
                return "fallback"
            }
        }
        val bridge = ManaBrainBridge(InactiveRuntime(), emptyList(), listOf(fallback))
        try {
            val failure = runCatching {
                bridge.probeLocalProvider("mana-llama-cpp-local", "probe")
            }.exceptionOrNull()
            assertTrue(failure != null)
            assertFalse(fallbackCalled)
        } finally {
            bridge.shutdown()
        }
    }

    @Test
    fun primaryLiteRtProbeUsesOnlyTheLoadedMainRuntime() = runBlocking {
        var fallbackCalled = false
        val runtime = object : LocalInferenceRuntime {
            override fun isReady() = true
            override fun modelName() = "gemma-4-E2B-it.litertlm"
            override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
                callback(Result.failure(UnsupportedOperationException()))
            }
            override fun generate(
                prompt: String,
                onChunk: (String) -> Unit,
                callback: (Result<Unit>) -> Unit
            ): LocalInferenceCancellation {
                assertTrue(prompt.contains("Ответь"))
                onChunk("Gemma ")
                onChunk("4 работает")
                callback(Result.success(Unit))
                return LocalInferenceCancellation()
            }
            override fun shutdown() = Unit
        }
        val fallback = object : InferenceProvider {
            override val id = "mana-llama-cpp-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                fallbackCalled = true
                return "wrong backend"
            }
        }
        val bridge = ManaBrainBridge(runtime, emptyList(), listOf(fallback))
        try {
            assertTrue(bridge.probePrimaryLiteRtModel("Ответь одним словом") == "Gemma 4 работает")
            assertFalse(fallbackCalled)
        } finally {
            bridge.shutdown()
        }
    }

    @Test
    fun cancellationHandleCancelsOnlyItsOwnInferenceJob() {
        val firstJob = Job()
        val secondJob = Job()
        val first = LocalInferenceCancellation()
        val second = LocalInferenceCancellation()
        first.attach(firstJob)
        second.attach(secondJob)

        first.cancel()

        assertTrue(firstJob.isCancelled)
        assertFalse(secondJob.isCancelled)
    }

    @Test
    fun cancellationBeforeQueuedWorkStartsCancelsJobWhenAttached() {
        val handle = LocalInferenceCancellation()
        handle.cancel()
        val queuedJob = Job()
        handle.attach(queuedJob)
        assertTrue(queuedJob.isCancelled)
    }

    @Test
    fun requestAfterShutdownCompletesCallbackWithFailure() {
        val runtime = object : LocalInferenceRuntime {
            override fun isReady() = false
            override fun modelName(): String? = null
            override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
                callback(Result.failure(UnsupportedOperationException()))
            }
            override fun generate(
                prompt: String,
                onChunk: (String) -> Unit,
                callback: (Result<Unit>) -> Unit
            ): LocalInferenceCancellation {
                callback(Result.failure(UnsupportedOperationException()))
                return LocalInferenceCancellation().also { it.cancel() }
            }
            override fun shutdown() = Unit
        }
        val bridge = ManaBrainBridge(runtime, emptyList())
        bridge.shutdown()
        bridge.shutdown()

        val completed = CountDownLatch(1)
        var succeeded: Boolean? = null
        bridge.respond(
            prompt = "test",
            onChunk = {},
            callback = { result ->
                succeeded = result.isSuccess
                completed.countDown()
            }
        )

        assertTrue("Callback was not completed", completed.await(1, TimeUnit.SECONDS))
        assertTrue("A request after shutdown must fail", succeeded == false)
    }
}
