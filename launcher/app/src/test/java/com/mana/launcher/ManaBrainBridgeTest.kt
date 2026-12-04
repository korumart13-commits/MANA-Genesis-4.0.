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
    fun bundledQwen3ProviderIsUsedWhenPrimaryRuntimeIsInactive() = runBlocking {
        var qwenCalled = false
        val qwen = object : InferenceProvider {
            override val id = "mana-llama-cpp-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                qwenCalled = true
                return "Qwen3 local answer"
            }
        }
        val bridge = ManaBrainBridge(InactiveRuntime(), emptyList(), listOf(qwen))
        try {
            val response = bridge.respondDetailed("Проверь локальную модель")
            assertTrue(response.local)
            assertTrue(response.text.contains("Qwen3 local answer"))
            assertTrue(qwenCalled)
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
    fun primaryQwen3ProbeUsesOnlyTheBundledLlamaProvider() = runBlocking {
        var qwenCalled = false
        var fallbackCalled = false
        val qwen = object : InferenceProvider {
            override val id = "mana-llama-cpp-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                qwenCalled = true
                assertTrue(prompt.startsWith(ManaPersona.SYSTEM_PROMPT))
                return "Qwen3 работает"
            }
        }
        val fallback = object : InferenceProvider {
            override val id = "dolphin-local"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                fallbackCalled = true
                return "wrong backend"
            }
        }
        val bridge = ManaBrainBridge(InactiveRuntime(), emptyList(), listOf(qwen, fallback))
        try {
            assertTrue(bridge.probePrimaryQwen3Model("Ответь одним словом").contains("Qwen3"))
            assertTrue(qwenCalled)
            assertFalse(fallbackCalled)
        } finally {
            bridge.shutdown()
        }
    }

}
