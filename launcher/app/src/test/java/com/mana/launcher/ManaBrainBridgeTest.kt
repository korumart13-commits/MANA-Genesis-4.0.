package com.mana.launcher

import com.mana.brain.InferenceProvider

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ManaBrainBridgeTest {
    @Test
    fun cancellationHandleCancelsOnlyItsOwnInferenceAction() {
        val firstCancelled = AtomicBoolean(false)
        val secondCancelled = AtomicBoolean(false)
        val first = LocalInferenceCancellation()
        val second = LocalInferenceCancellation()
        first.attach { firstCancelled.set(true) }
        second.attach { secondCancelled.set(true) }

        first.cancel()

        assertTrue(firstCancelled.get())
        assertFalse(secondCancelled.get())
    }

    @Test
    fun cancellationBeforeQueuedWorkStartsRunsActionWhenAttached() {
        val handle = LocalInferenceCancellation()
        val cancelled = AtomicBoolean(false)
        handle.cancel()
        handle.attach { cancelled.set(true) }
        assertTrue(cancelled.get())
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
    @Test
    fun localInferenceReceivesUserPromptWithoutDuplicatingRuntimeSystemInstruction() = runBlocking {
        var receivedPrompt: String? = null
        val runtime = object : LocalInferenceRuntime {
            override fun isReady() = true
            override fun modelName(): String? = "test-local"
            override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
                callback(Result.success("test-local"))
            }
            override fun generate(
                prompt: String,
                onChunk: (String) -> Unit,
                callback: (Result<Unit>) -> Unit
            ): LocalInferenceCancellation {
                receivedPrompt = prompt
                onChunk("Ответ MANA")
                callback(Result.success(Unit))
                return LocalInferenceCancellation()
            }
            override fun shutdown() = Unit
        }

        val response = ManaBrainBridge(runtime, emptyList()).respondDetailed("Проверь характер MANA")

        assertEquals("Проверь характер MANA", receivedPrompt)
        assertTrue(response.local)
    }
    @Test
    fun cloudFallbackReceivesTheSameUnifiedMANAIdentity() = runBlocking {
        var receivedPrompt: String? = null
        val runtime = object : LocalInferenceRuntime {
            override fun isReady() = false
            override fun modelName(): String? = null
            override fun load(modelFile: File, callback: (Result<String>) -> Unit) = Unit
            override fun generate(prompt: String, onChunk: (String) -> Unit, callback: (Result<Unit>) -> Unit) =
                LocalInferenceCancellation().also { callback(Result.failure(IllegalStateException("no local model"))) }
            override fun shutdown() = Unit
        }
        val cloud = object : InferenceProvider {
            override val id = "test-cloud"
            override fun isAvailable() = true
            override suspend fun generate(prompt: String): String {
                receivedPrompt = prompt
                return "Ответ облачного провайдера"
            }
        }

        val response = ManaBrainBridge(runtime, cloud).respondDetailed(
            prompt = "Продолжи проект MANA",
            allowCloud = true
        )

        assertTrue(receivedPrompt.orEmpty().contains(ManaPersona.SYSTEM_PROMPT))
        assertTrue(receivedPrompt.orEmpty().contains("Продолжи проект MANA"))
        assertTrue(response.text.contains("Ответ облачного провайдера"))
        assertFalse(response.local)
    }
}
