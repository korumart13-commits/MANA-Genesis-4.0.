package com.mana.os.core

import java.time.Clock
import java.time.Duration
import java.time.Instant

enum class ManaThermalSeverity(val level: Int) {
    NONE(0), LIGHT(1), MODERATE(2), SEVERE(3), CRITICAL(4), EMERGENCY(5), SHUTDOWN(6)
}

enum class ManaTaskPriority { BACKGROUND, NORMAL, USER_INTERACTIVE, CRITICAL }

enum class ManaPerformanceMode { PERFORMANCE, BALANCED, SAVER, THROTTLED, DENIED }

/**
 * Device-neutral resource telemetry. Android/OEM code supplies this snapshot through
 * a provider; the JVM core never assumes a particular SoC, GPU, NPU or memory size.
 */
data class ManaResourceSnapshot(
    val totalMemoryBytes: Long,
    val availableMemoryBytes: Long,
    val cpuCoreCount: Int,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val thermalSeverity: ManaThermalSeverity,
    val supportedAccelerators: Set<String> = emptySet(),
    val capturedAt: Instant
) {
    init {
        require(totalMemoryBytes > 0L)
        require(availableMemoryBytes in 0L..totalMemoryBytes)
        require(cpuCoreCount in 1..256)
        require(batteryPercent in 0..100)
        require(supportedAccelerators.size <= 16)
        require(supportedAccelerators.all { it.matches(Regex("[a-z][a-z0-9_.-]{0,47}")) })
    }
}

fun interface ManaResourceSnapshotProvider {
    fun readSnapshot(): ManaResourceSnapshot
}

/**
 * Model memory values are estimates supplied by the selected backend/model manifest.
 * They are not hard-coded for Gemma or for a specific chip.
 */
data class ManaInferenceDemand(
    val modelWeightsBytes: Long,
    val modelAlreadyLoaded: Boolean,
    val bytesPerCachedToken: Long,
    val requestedContextTokens: Int,
    val requestedOutputTokens: Int,
    val priority: ManaTaskPriority = ManaTaskPriority.NORMAL,
    val requestedAccelerator: String? = null
) {
    init {
        require(modelWeightsBytes >= 0L)
        require(bytesPerCachedToken > 0L)
        require(requestedContextTokens in 1..131_072)
        require(requestedOutputTokens in 1..32_768)
        require(requestedAccelerator == null ||
            requestedAccelerator.matches(Regex("[a-z][a-z0-9_.-]{0,47}")))
    }
}

data class ManaResourcePolicy(
    val systemReserveBytes: Long = 1_536L * 1024L * 1024L,
    val runtimeReserveBytes: Long = 384L * 1024L * 1024L,
    val minimumContextTokens: Int = 256,
    val maximumContextTokens: Int = 8_192,
    val minimumOutputTokens: Int = 16,
    val maximumOutputTokens: Int = 1_024,
    val maximumCpuThreads: Int = 4,
    val backgroundMinimumBatteryPercent: Int = 20,
    val criticalMinimumBatteryPercent: Int = 8,
    val saverBatteryPercent: Int = 30,
    val maximumSnapshotAge: Duration = Duration.ofSeconds(30)
) {
    init {
        require(systemReserveBytes >= 0L && runtimeReserveBytes >= 0L)
        require(minimumContextTokens in 1..131_072)
        require(maximumContextTokens >= minimumContextTokens && maximumContextTokens <= 131_072)
        require(minimumOutputTokens in 1..32_768)
        require(maximumOutputTokens >= minimumOutputTokens && maximumOutputTokens <= 32_768)
        require(maximumCpuThreads in 1..64)
        require(backgroundMinimumBatteryPercent in 0..100)
        require(criticalMinimumBatteryPercent in 0..100)
        require(saverBatteryPercent in 0..100)
        require(maximumSnapshotAge > Duration.ZERO)
    }
}

data class ManaInferenceBudget(
    val allowed: Boolean,
    val mode: ManaPerformanceMode,
    val contextTokens: Int,
    val outputTokens: Int,
    val cpuThreads: Int,
    val accelerator: String?,
    val estimatedAdditionalMemoryBytes: Long,
    val availableMemoryBytes: Long,
    val reason: String,
    val evaluatedAt: Instant
)

/**
 * MANA's device-neutral resource governor.
 *
 * It computes a bounded inference budget; it does not overclock hardware, unlock
 * an undocumented accelerator, disable thermal controls or bypass Android power policy.
 */
class ManaEngineResourceGovernor(
    private val snapshotProvider: ManaResourceSnapshotProvider,
    private val policy: ManaResourcePolicy = ManaResourcePolicy(),
    private val clock: Clock = Clock.systemUTC()
) {
    /** Read a fresh, device-supplied snapshot for diagnostics without inventing model estimates. */
    fun snapshot(): ManaResourceSnapshot = snapshotProvider.readSnapshot()

    fun evaluate(demand: ManaInferenceDemand): ManaInferenceBudget =
        evaluate(demand, snapshotProvider.readSnapshot())

    fun evaluate(demand: ManaInferenceDemand, snapshot: ManaResourceSnapshot): ManaInferenceBudget {
        val now = clock.instant()
        val age = Duration.between(snapshot.capturedAt, now)
        if (age.isNegative || age > policy.maximumSnapshotAge) {
            return denied(snapshot, now, "Resource snapshot is stale or timestamped in the future.")
        }
        if (snapshot.thermalSeverity.level >= ManaThermalSeverity.CRITICAL.level) {
            return denied(snapshot, now, "Inference paused because device thermal severity is critical.")
        }
        if (!snapshot.isCharging && snapshot.batteryPercent < policy.criticalMinimumBatteryPercent &&
            demand.priority != ManaTaskPriority.CRITICAL
        ) {
            return denied(snapshot, now, "Battery is below the minimum level for non-critical inference.")
        }
        if (!snapshot.isCharging && snapshot.batteryPercent < policy.backgroundMinimumBatteryPercent &&
            demand.priority == ManaTaskPriority.BACKGROUND
        ) {
            return denied(snapshot, now, "Background inference paused to preserve battery.")
        }
        if (snapshot.thermalSeverity.level >= ManaThermalSeverity.SEVERE.level &&
            demand.priority == ManaTaskPriority.BACKGROUND
        ) {
            return denied(snapshot, now, "Background inference paused due to severe device temperature.")
        }

        val fixedReserve = safeAdd(policy.systemReserveBytes, policy.runtimeReserveBytes)
        val modelMemory = if (demand.modelAlreadyLoaded) 0L else demand.modelWeightsBytes
        if (Long.MAX_VALUE - fixedReserve < modelMemory) {
            return denied(snapshot, now, "Model memory estimate exceeds the available addressable budget.")
        }
        val fixedAndModelMemory = fixedReserve + modelMemory
        val availableForCache = snapshot.availableMemoryBytes - fixedAndModelMemory
        if (availableForCache <= 0L) {
            return denied(snapshot, now, "Insufficient free memory for the model and required system reserves.")
        }

        val tokenCapacityLong = availableForCache / demand.bytesPerCachedToken
        val tokenCapacity = tokenCapacityLong.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (tokenCapacity < policy.minimumContextTokens + policy.minimumOutputTokens) {
            return denied(snapshot, now, "Insufficient memory for the minimum context and output cache.")
        }

        val outputTokens = minOf(
            demand.requestedOutputTokens,
            policy.maximumOutputTokens,
            tokenCapacity - policy.minimumContextTokens
        )
        if (outputTokens < policy.minimumOutputTokens) {
            return denied(snapshot, now, "Insufficient memory for the minimum output budget.")
        }
        val contextTokens = minOf(
            demand.requestedContextTokens,
            policy.maximumContextTokens,
            tokenCapacity - outputTokens
        )
        if (contextTokens < policy.minimumContextTokens) {
            return denied(snapshot, now, "Insufficient memory for the minimum context window.")
        }

        val memoryForCache = safeMultiply(
            demand.bytesPerCachedToken,
            contextTokens.toLong() + outputTokens.toLong()
        )
        val additionalMemory = safeAdd(modelMemory, safeAdd(fixedReserve, memoryForCache))

        var mode = when {
            snapshot.thermalSeverity.level >= ManaThermalSeverity.MODERATE.level -> ManaPerformanceMode.THROTTLED
            !snapshot.isCharging && snapshot.batteryPercent < policy.saverBatteryPercent -> ManaPerformanceMode.SAVER
            snapshot.batteryPercent >= 60 && snapshot.thermalSeverity == ManaThermalSeverity.NONE ->
                ManaPerformanceMode.PERFORMANCE
            else -> ManaPerformanceMode.BALANCED
        }

        var threads = minOf(snapshot.cpuCoreCount, policy.maximumCpuThreads)
        if (mode == ManaPerformanceMode.THROTTLED || mode == ManaPerformanceMode.SAVER) {
            threads = maxOf(1, threads / 2)
        }

        val accelerator = demand.requestedAccelerator?.takeIf {
            it in snapshot.supportedAccelerators &&
                snapshot.thermalSeverity.level < ManaThermalSeverity.SEVERE.level
        }
        val reason = when {
            demand.requestedAccelerator != null && accelerator == null ->
                "Allowed with CPU fallback; requested accelerator is not reported as available and thermally usable."
            mode == ManaPerformanceMode.THROTTLED ->
                "Allowed with reduced threads and a memory-bounded context due to thermal load."
            mode == ManaPerformanceMode.SAVER ->
                "Allowed in battery-saver mode with reduced CPU threads."
            else -> "Allowed within current memory, battery and thermal budgets."
        }

        return ManaInferenceBudget(
            allowed = true,
            mode = mode,
            contextTokens = contextTokens,
            outputTokens = outputTokens,
            cpuThreads = threads,
            accelerator = accelerator,
            estimatedAdditionalMemoryBytes = additionalMemory,
            availableMemoryBytes = snapshot.availableMemoryBytes,
            reason = reason,
            evaluatedAt = now
        )
    }

    private fun denied(
        snapshot: ManaResourceSnapshot,
        now: Instant,
        reason: String
    ) = ManaInferenceBudget(
        allowed = false,
        mode = ManaPerformanceMode.DENIED,
        contextTokens = 0,
        outputTokens = 0,
        cpuThreads = 0,
        accelerator = null,
        estimatedAdditionalMemoryBytes = 0L,
        availableMemoryBytes = snapshot.availableMemoryBytes,
        reason = reason,
        evaluatedAt = now
    )

    private fun safeAdd(left: Long, right: Long): Long {
        require(left >= 0L && right >= 0L)
        require(Long.MAX_VALUE - left >= right) { "Resource memory estimate overflowed." }
        return left + right
    }

    private fun safeMultiply(left: Long, right: Long): Long {
        require(left >= 0L && right >= 0L)
        if (left == 0L || right == 0L) return 0L
        require(left <= Long.MAX_VALUE / right) { "Resource memory estimate overflowed." }
        return left * right
    }
}
