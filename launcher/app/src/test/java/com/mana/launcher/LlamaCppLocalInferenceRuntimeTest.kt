package com.mana.launcher

import com.mana.os.core.ManaEngineResourceGovernor
import com.mana.os.core.ManaLlamaCppRuntime
import com.mana.os.core.ManaResourceSnapshot
import com.mana.os.core.ManaResourceSnapshotProvider
import com.mana.os.core.ManaThermalSeverity
import java.io.File
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class LlamaCppLocalInferenceRuntimeTest {
    private class FakeNativeRuntime(
        private val blockGeneration: Boolean = false
    ) : ManaLlamaCppRuntime {
        var loads = 0
        var releases = 0
        var activeRequestId: Long? = null
        var cancelledRequestId: Long? = null
        val generationStarted = CountDownLatch(1)
        val generationCancelled = CountDownLatch(1)

        override fun loadModel(modelPath: String, contextSize: Int, threads: Int): Long {
            loads++
            return 101L
        }

        override fun generate(
            modelHandle: Long,
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            requestId: Long
        ): String {
            activeRequestId = requestId
            generationStarted.countDown()
            if (blockGeneration) {
                check(generationCancelled.await(5, TimeUnit.SECONDS)) {
                    "Native cancellation did not arrive."
                }
                throw CancellationException("cancelled by test")
            }
            return "MANA local response"
        }

        override fun cancelGeneration(modelHandle: Long, requestId: Long) {
            cancelledRequestId = requestId
            generationCancelled.countDown()
        }

        override fun releaseModel(modelHandle: Long) {
            releases++
        }
    }

    private fun governor(
        thermal: ManaThermalSeverity = ManaThermalSeverity.NONE
    ) = ManaEngineResourceGovernor(
        snapshotProvider = ManaResourceSnapshotProvider {
            ManaResourceSnapshot(
                totalMemoryBytes = 8L * 1024L * 1024L * 1024L,
                availableMemoryBytes = 6L * 1024L * 1024L * 1024L,
                cpuCoreCount = 8,
                batteryPercent = 85,
                isCharging = true,
                thermalSeverity = thermal,
                supportedAccelerators = emptySet(),
                capturedAt = Instant.now()
            )
        }
    )

    private fun ggufFile(): File {
        val file = File.createTempFile("mana-local-test-", ".gguf")
        file.writeBytes(byteArrayOf(71, 71, 85, 70, 3, 0, 0, 0))
        return file
    }

    @Test
    fun loadsGGUFAndRunsLocalInferenceThroughMANAResourceGovernor() {
        val file = ggufFile()
        val native = FakeNativeRuntime()
        val runtime = LlamaCppLocalInferenceRuntime(
            resourceGovernor = governor(),
            nativeRuntimeFactory = { native }
        )
        val loaded = CountDownLatch(1)
        val loadResult = AtomicReference<Result<String>?>(null)
        val completed = CountDownLatch(1)
        val inferenceResult = AtomicReference<Result<Unit>?>(null)
        val chunks = mutableListOf<String>()

        try {
            runtime.load(file) {
                loadResult.set(it)
                loaded.countDown()
            }
            assertTrue("GGUF load did not finish", loaded.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(loadResult.get()).isSuccess)
            assertTrue(runtime.isReady())
            assertEquals(1, native.loads)

            runtime.generate(
                prompt = "hello MANA",
                onChunk = { synchronized(chunks) { chunks += it } },
                callback = {
                    inferenceResult.set(it)
                    completed.countDown()
                }
            )
            assertTrue("Local inference did not complete", completed.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(inferenceResult.get()).isSuccess)
            assertEquals(listOf("MANA local response"), synchronized(chunks) { chunks.toList() })
            assertTrue(requireNotNull(native.activeRequestId) > 0L)
        } finally {
            runtime.shutdown()
            file.delete()
        }
    }

    @Test
    fun rejectsInvalidGGUFHeaderBeforeNativeModelLoad() {
        val file = File.createTempFile("mana-invalid-test-", ".gguf")
        file.writeBytes(byteArrayOf(0, 1, 2, 3))
        val native = FakeNativeRuntime()
        val runtime = LlamaCppLocalInferenceRuntime(
            resourceGovernor = governor(),
            nativeRuntimeFactory = { native }
        )
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<String>?>(null)

        try {
            runtime.load(file) {
                result.set(it)
                completed.countDown()
            }
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(result.get()).isFailure)
            assertFalse(runtime.isReady())
            assertEquals(0, native.loads)
        } finally {
            runtime.shutdown()
            file.delete()
        }
    }

    @Test
    fun criticalThermalStatePreventsNativeModelLoad() {
        val file = ggufFile()
        val native = FakeNativeRuntime()
        val runtime = LlamaCppLocalInferenceRuntime(
            resourceGovernor = governor(ManaThermalSeverity.CRITICAL),
            nativeRuntimeFactory = { native }
        )
        val completed = CountDownLatch(1)
        val result = AtomicReference<Result<String>?>(null)

        try {
            runtime.load(file) {
                result.set(it)
                completed.countDown()
            }
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(result.get()).isFailure)
            assertFalse(runtime.isReady())
            assertEquals(0, native.loads)
        } finally {
            runtime.shutdown()
            file.delete()
        }
    }

    @Test
    fun cancellationReachesOnlyTheActiveNativeRequest() {
        val file = ggufFile()
        val native = FakeNativeRuntime(blockGeneration = true)
        val runtime = LlamaCppLocalInferenceRuntime(
            resourceGovernor = governor(),
            nativeRuntimeFactory = { native }
        )
        val loaded = CountDownLatch(1)
        val loadResult = AtomicReference<Result<String>?>(null)
        val completed = CountDownLatch(1)
        val inferenceResult = AtomicReference<Result<Unit>?>(null)

        try {
            runtime.load(file) {
                loadResult.set(it)
                loaded.countDown()
            }
            assertTrue(loaded.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(loadResult.get()).isSuccess)

            val cancellation = runtime.generate(
                prompt = "cancel this local task",
                onChunk = {},
                callback = {
                    inferenceResult.set(it)
                    completed.countDown()
                }
            )
            assertTrue("Native generation did not start", native.generationStarted.await(5, TimeUnit.SECONDS))
            val activeId = requireNotNull(native.activeRequestId)
            cancellation.cancel()

            assertTrue("Native cancellation did not arrive", native.generationCancelled.await(5, TimeUnit.SECONDS))
            assertEquals(activeId, native.cancelledRequestId)
            assertTrue("Cancellation callback did not complete", completed.await(5, TimeUnit.SECONDS))
            assertTrue(requireNotNull(inferenceResult.get()).isFailure)
        } finally {
            runtime.shutdown()
            file.delete()
        }
    }
}
