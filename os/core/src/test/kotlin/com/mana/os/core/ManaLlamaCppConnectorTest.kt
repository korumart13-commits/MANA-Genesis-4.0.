package com.mana.os.core

import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ManaLlamaCppConnectorTest {
    private class FakeRuntime : ManaLlamaCppRuntime {
        var loads = 0
        var releases = 0
        var lastPrompt: String? = null
        var lastContextSize: Int? = null
        var lastThreads: Int? = null
        var lastMaxTokens: Int? = null
        var lastRequestId: Long? = null
        val cancelledRequestIds = mutableListOf<Long>()
        override fun loadModel(modelPath: String, contextSize: Int, threads: Int): Long {
            loads++
            lastContextSize = contextSize
            lastThreads = threads
            return 42L + loads
        }
        override fun generate(
            modelHandle: Long,
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            requestId: Long
        ): String {
            lastPrompt = prompt
            lastMaxTokens = maxTokens
            lastRequestId = requestId
            return "local response"
        }
        override fun cancelGeneration(modelHandle: Long, requestId: Long) {
            cancelledRequestIds += requestId
        }
        override fun releaseModel(modelHandle: Long) { releases++ }
    }

    private fun envelope(prompt: String, sensitive: Boolean = false) =
        "MANA-REASONING/1\nsensitive=$sensitive\nprompt-length=${prompt.length}\n$prompt"

    @Test
    fun loadsGgufOnceAndUsesLocalRuntime() = runBlocking {
        val model = File.createTempFile("mana-test-", ".gguf")
        val runtime = FakeRuntime()
        try {
            val connector = ManaLlamaCppConnector(model, runtime)
            assertEquals("local response", connector.execute("chat.respond", envelope("hello")))
            assertEquals("local response", connector.execute("chat.respond", envelope("again")))
            assertEquals(1, runtime.loads)
            assertEquals("again", runtime.lastPrompt)
            connector.close()
            assertEquals(1, runtime.releases)
        } finally {
            model.delete()
        }
    }


    @Test
    fun resourceGovernorBudgetControlsModelContextThreadsAndOutput() = runBlocking {
        val model = File.createTempFile("mana-budget-", ".gguf")
        model.writeBytes(ByteArray(1024 * 1024))
        val runtime = FakeRuntime()
        try {
            val governor = ManaEngineResourceGovernor(
                snapshotProvider = ManaResourceSnapshotProvider {
                    ManaResourceSnapshot(
                        totalMemoryBytes = 8L * 1024L * 1024L * 1024L,
                        availableMemoryBytes = 6L * 1024L * 1024L * 1024L,
                        cpuCoreCount = 8,
                        batteryPercent = 80,
                        isCharging = true,
                        thermalSeverity = ManaThermalSeverity.NONE,
                        supportedAccelerators = setOf("adreno"),
                        capturedAt = Instant.now()
                    )
                }
            )
            val connector = ManaLlamaCppConnector(
                modelFile = model,
                runtime = runtime,
                resourceGovernor = governor,
                resourceProfile = ManaLlamaCppResourceProfile(
                    bytesPerCachedToken = 1024L,
                    contextTokens = 2_048,
                    outputTokens = 256,
                    requestedAccelerator = "adreno"
                )
            )

            assertEquals("local response", connector.execute("chat.respond", envelope("hello")))
            assertEquals(1, runtime.loads)
            assertEquals(2_304, runtime.lastContextSize)
            assertEquals(4, runtime.lastThreads)
            assertEquals(256, runtime.lastMaxTokens)
            connector.close()
            assertEquals(1, runtime.releases)
        } finally {
            model.delete()
        }
    }

    @Test
    fun resourceGovernorCanPauseInferenceAtCriticalThermalState() = runBlocking {
        val model = File.createTempFile("mana-hot-", ".gguf")
        model.writeBytes(ByteArray(1024 * 1024))
        val runtime = FakeRuntime()
        try {
            val governor = ManaEngineResourceGovernor(
                snapshotProvider = ManaResourceSnapshotProvider {
                    ManaResourceSnapshot(
                        totalMemoryBytes = 8L * 1024L * 1024L * 1024L,
                        availableMemoryBytes = 6L * 1024L * 1024L * 1024L,
                        cpuCoreCount = 8,
                        batteryPercent = 80,
                        isCharging = true,
                        thermalSeverity = ManaThermalSeverity.CRITICAL,
                        supportedAccelerators = setOf("adreno"),
                        capturedAt = Instant.now()
                    )
                }
            )
            val connector = ManaLlamaCppConnector(
                modelFile = model,
                runtime = runtime,
                resourceGovernor = governor,
                resourceProfile = ManaLlamaCppResourceProfile(bytesPerCachedToken = 1024L)
            )

            assertFailsWith<IllegalStateException> {
                runBlocking { connector.execute("chat.respond", envelope("do not run")) }
            }
            assertEquals(0, runtime.loads)
            assertEquals(null, runtime.lastPrompt)
        } finally {
            model.delete()
        }
    }

    @Test
    fun resourceGovernorReconfiguresLoadedModelWhenThreadBudgetChanges() = runBlocking {
        val model = File.createTempFile("mana-rebudget-", ".gguf")
        model.writeBytes(ByteArray(1024 * 1024))
        val runtime = FakeRuntime()
        var thermal = ManaThermalSeverity.NONE
        try {
            val governor = ManaEngineResourceGovernor(
                snapshotProvider = ManaResourceSnapshotProvider {
                    ManaResourceSnapshot(
                        totalMemoryBytes = 8L * 1024L * 1024L * 1024L,
                        availableMemoryBytes = 6L * 1024L * 1024L * 1024L,
                        cpuCoreCount = 8,
                        batteryPercent = 80,
                        isCharging = true,
                        thermalSeverity = thermal,
                        supportedAccelerators = setOf("adreno"),
                        capturedAt = Instant.now()
                    )
                }
            )
            val connector = ManaLlamaCppConnector(
                modelFile = model,
                runtime = runtime,
                resourceGovernor = governor,
                resourceProfile = ManaLlamaCppResourceProfile(bytesPerCachedToken = 1024L)
            )

            connector.execute("chat.respond", envelope("first"))
            assertEquals(4, runtime.lastThreads)

            thermal = ManaThermalSeverity.SEVERE
            connector.execute("chat.respond", envelope("second"))
            assertEquals(2, runtime.lastThreads)
            assertEquals(2, runtime.loads)
            assertEquals(1, runtime.releases)
            connector.close()
            assertEquals(2, runtime.releases)
        } finally {
            model.delete()
        }
    }

    @Test
    fun requiresResourceProfileWhenGovernorIsConfigured() {
        val model = File.createTempFile("mana-invalid-resource-", ".gguf")
        try {
            val governor = ManaEngineResourceGovernor(
                snapshotProvider = ManaResourceSnapshotProvider {
                    ManaResourceSnapshot(
                        totalMemoryBytes = 4L,
                        availableMemoryBytes = 4L,
                        cpuCoreCount = 1,
                        batteryPercent = 100,
                        isCharging = true,
                        thermalSeverity = ManaThermalSeverity.NONE,
                        capturedAt = Instant.now()
                    )
                }
            )
            assertFailsWith<IllegalArgumentException> {
                ManaLlamaCppConnector(model, FakeRuntime(), resourceGovernor = governor)
            }
        } finally {
            model.delete()
        }
    }


    @Test
    fun prepareLoadsNativeModelBeforeRuntimeReportsReady() = runBlocking {
        val model = File.createTempFile("mana-prepare-", ".gguf")
        model.writeBytes(ByteArray(1024))
        val runtime = FakeRuntime()
        try {
            val connector = ManaLlamaCppConnector(model, runtime)
            assertEquals(null, connector.prepare())
            assertEquals(1, runtime.loads)
            assertEquals("local response", connector.execute("chat.respond", envelope("hello")))
            assertEquals(1, runtime.loads)
            connector.close()
            assertEquals(1, runtime.releases)
        } finally {
            model.delete()
        }
    }

    @Test
    fun cancellationTargetsOnlyTheActiveRequestId() = runBlocking {
        val model = File.createTempFile("mana-cancel-", ".gguf")
        model.writeBytes(ByteArray(1024))
        val runtime = FakeRuntime()
        try {
            val connector = ManaLlamaCppConnector(model, runtime)
            connector.execute("chat.respond", envelope("first"))
            val activeId = requireNotNull(runtime.lastRequestId)

            connector.cancelCurrent()

            assertEquals(listOf(activeId), runtime.cancelledRequestIds)
            connector.execute("chat.respond", envelope("second"))
            val nextId = requireNotNull(runtime.lastRequestId)
            assertTrue(nextId > activeId)
            connector.close()
        } finally {
            model.delete()
        }
    }

    @Test
    fun rejectsWrongCapability() = runBlocking {
        val model = File.createTempFile("mana-test-", ".gguf")
        try {
            val connector = ManaLlamaCppConnector(model, FakeRuntime())
            assertFailsWith<IllegalArgumentException> {
                runBlocking { connector.execute("files.delete", envelope("hello")) }
            }
        } finally {
            model.delete()
        }
    }

    @Test
    fun rejectsMalformedPromptLength() = runBlocking {
        val model = File.createTempFile("mana-test-", ".gguf")
        try {
            val connector = ManaLlamaCppConnector(model, FakeRuntime())
            assertFailsWith<IllegalArgumentException> {
                runBlocking { connector.execute("chat.respond", "MANA-REASONING/1\nsensitive=false\nprompt-length=99\nhello") }
            }
        } finally {
            model.delete()
        }
    }

    @Test
    fun rejectsNonGgufFile() {
        val model = File.createTempFile("mana-test-", ".litertlm")
        try {
            assertFailsWith<IllegalArgumentException> {
                ManaLlamaCppConnector(model, FakeRuntime())
            }
        } finally {
            model.delete()
        }
    }
}
