package com.mana.launcher

import org.junit.Assert.assertTrue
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
    fun localInferenceReceivesTheSameUnifiedPersonaAsCloudInference() = runBlocking {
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

        assertTrue(receivedPrompt.orEmpty().contains(ManaPersona.SYSTEM_PROMPT))
        assertTrue(receivedPrompt.orEmpty().contains("Запрос владельца:"))
        assertTrue(receivedPrompt.orEmpty().endsWith("Проверь характер MANA"))
        assertTrue(response.local)
    }
}
