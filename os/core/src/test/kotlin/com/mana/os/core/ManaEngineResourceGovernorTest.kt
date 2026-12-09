package com.mana.os.core

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManaEngineResourceGovernorTest {
    private val now = Instant.parse("2026-12-09T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private fun snapshot(
        totalMemory: Long = 8L * GB,
        availableMemory: Long = 6L * GB,
        cpuCores: Int = 8,
        battery: Int = 80,
        charging: Boolean = true,
        thermal: ManaThermalSeverity = ManaThermalSeverity.NONE,
        accelerators: Set<String> = setOf("adreno"),
        capturedAt: Instant = now
    ) = ManaResourceSnapshot(
        totalMemoryBytes = totalMemory,
        availableMemoryBytes = availableMemory,
        cpuCoreCount = cpuCores,
        batteryPercent = battery,
        isCharging = charging,
        thermalSeverity = thermal,
        supportedAccelerators = accelerators,
        capturedAt = capturedAt
    )

    private fun demand(
        modelBytes: Long = 2L * GB,
        alreadyLoaded: Boolean = false,
        bytesPerToken: Long = 128L * 1024L,
        context: Int = 4_096,
        output: Int = 512,
        priority: ManaTaskPriority = ManaTaskPriority.NORMAL,
        accelerator: String? = "adreno"
    ) = ManaInferenceDemand(
        modelWeightsBytes = modelBytes,
        modelAlreadyLoaded = alreadyLoaded,
        bytesPerCachedToken = bytesPerToken,
        requestedContextTokens = context,
        requestedOutputTokens = output,
        priority = priority,
        requestedAccelerator = accelerator
    )

    private fun governor(
        policy: ManaResourcePolicy = ManaResourcePolicy()
    ) = ManaEngineResourceGovernor(
        snapshotProvider = ManaResourceSnapshotProvider { snapshot() },
        policy = policy,
        clock = clock
    )

    @Test
    fun healthyDeviceReceivesBoundedPerformanceBudget() {
        val budget = governor().evaluate(demand())

        assertTrue(budget.allowed)
        assertEquals(ManaPerformanceMode.PERFORMANCE, budget.mode)
        assertEquals(4_096, budget.contextTokens)
        assertEquals(512, budget.outputTokens)
        assertEquals(4, budget.cpuThreads)
        assertEquals("adreno", budget.accelerator)
        assertTrue(budget.estimatedAdditionalMemoryBytes <= budget.availableMemoryBytes)
        assertEquals(now, budget.evaluatedAt)
    }

    @Test
    fun lowMemoryShrinksContextBeforeRejectingInference() {
        val budget = governor().evaluate(
            demand(
                modelBytes = 0L,
                bytesPerToken = 1024L * 1024L,
                context = 4_096,
                output = 512,
                accelerator = null
            ),
            snapshot(availableMemory = 2_400L * 1024L * 1024L, accelerators = emptySet())
        )

        assertTrue(budget.allowed)
        assertTrue(budget.contextTokens < 4_096)
        assertTrue(budget.contextTokens >= 256)
        assertTrue(budget.estimatedAdditionalMemoryBytes <= budget.availableMemoryBytes)
    }

    @Test
    fun loadedModelIsNotDoubleCountedAgainstAvailableMemory() {
        val governor = governor()
        val notLoaded = governor.evaluate(
            demand(modelBytes = 2L * GB, alreadyLoaded = false),
            snapshot(availableMemory = 2_400L * 1024L * 1024L)
        )
        val loaded = governor.evaluate(
            demand(modelBytes = 2L * GB, alreadyLoaded = true),
            snapshot(availableMemory = 2_400L * 1024L * 1024L)
        )

        assertFalse(notLoaded.allowed)
        assertTrue(loaded.allowed)
    }

    @Test
    fun criticalThermalStateStopsInference() {
        val budget = governor().evaluate(
            demand(),
            snapshot(thermal = ManaThermalSeverity.CRITICAL)
        )

        assertFalse(budget.allowed)
        assertEquals(ManaPerformanceMode.DENIED, budget.mode)
        assertEquals(0, budget.cpuThreads)
        assertNull(budget.accelerator)
    }

    @Test
    fun backgroundInferencePausesOnLowBattery() {
        val budget = governor().evaluate(
            demand(priority = ManaTaskPriority.BACKGROUND),
            snapshot(battery = 15, charging = false)
        )

        assertFalse(budget.allowed)
        assertEquals(ManaPerformanceMode.DENIED, budget.mode)
    }

    @Test
    fun staleTelemetryFailsClosed() {
        val budget = governor().evaluate(
            demand(),
            snapshot(capturedAt = now.minus(Duration.ofMinutes(2)))
        )

        assertFalse(budget.allowed)
        assertTrue(budget.reason.contains("stale"))
    }

    @Test
    fun unverifiedOrThermallyUnavailableAcceleratorFallsBackToCpu() {
        val unsupported = governor().evaluate(
            demand(accelerator = "qualcomm_qnn"),
            snapshot(accelerators = setOf("adreno"))
        )
        val hot = governor().evaluate(
            demand(accelerator = "adreno"),
            snapshot(thermal = ManaThermalSeverity.SEVERE)
        )

        assertTrue(unsupported.allowed)
        assertNull(unsupported.accelerator)
        assertTrue(unsupported.reason.contains("CPU fallback"))
        assertTrue(hot.allowed)
        assertNull(hot.accelerator)
        assertEquals(ManaPerformanceMode.THROTTLED, hot.mode)
        assertTrue(hot.cpuThreads <= 2)
    }

    @Test
    fun hugeModelEstimateIsRejectedWithoutOverflow() {
        val budget = governor().evaluate(
            demand(modelBytes = Long.MAX_VALUE),
            snapshot()
        )

        assertFalse(budget.allowed)
        assertEquals(ManaPerformanceMode.DENIED, budget.mode)
        assertTrue(budget.reason.contains("exceeds"))
    }

    @Test
    fun saverModeReducesCpuThreads() {
        val budget = governor().evaluate(
            demand(priority = ManaTaskPriority.USER_INTERACTIVE, accelerator = null),
            snapshot(battery = 25, charging = false, cpuCores = 8)
        )

        assertTrue(budget.allowed)
        assertEquals(ManaPerformanceMode.SAVER, budget.mode)
        assertEquals(2, budget.cpuThreads)
    }

    companion object {
        private const val GB = 1024L * 1024L * 1024L
    }
}
