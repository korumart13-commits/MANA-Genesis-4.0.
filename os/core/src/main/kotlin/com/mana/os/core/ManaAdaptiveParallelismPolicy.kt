package com.mana.os.core

enum class ManaThermalLevel { UNKNOWN, COOL, MODERATE, WARM, HOT, SEVERE, CRITICAL }

data class ManaResourceSnapshot(
    val availableMemoryFraction: Double,
    val cpuLoadFraction: Double,
    val thermalLevel: ManaThermalLevel,
    val batterySaverEnabled: Boolean = false,
    val batteryFraction: Double = 1.0,
    val charging: Boolean = false
) {
    init {
        require(availableMemoryFraction in 0.0..1.0)
        require(cpuLoadFraction in 0.0..1.0)
        require(batteryFraction in 0.0..1.0)
    }
}

data class ManaParallelismDecision(
    val workers: Int,
    val reason: String
)

fun interface ManaResourceSnapshotProvider {
    fun current(): ManaResourceSnapshot
}

/**
 * Conservative policy: unknown device telemetry never increases concurrency.
 * Values are advisory; Android integration must supply trustworthy telemetry.
 */
class ManaAdaptiveParallelismPolicy(
    private val hardLimit: Int = ManaParallelWorkerPool.MAX_PARALLELISM_LIMIT
) {
    init {
        require(hardLimit in 1..ManaParallelWorkerPool.MAX_PARALLELISM_LIMIT)
    }

    fun decide(snapshot: ManaResourceSnapshot): ManaParallelismDecision {
        if (snapshot.thermalLevel in setOf(ManaThermalLevel.UNKNOWN, ManaThermalLevel.HOT, ManaThermalLevel.SEVERE, ManaThermalLevel.CRITICAL)) {
            return ManaParallelismDecision(1, "Thermal state requires conservative single-worker mode")
        }
        if (snapshot.availableMemoryFraction < 0.20 || snapshot.cpuLoadFraction >= 0.85 ||
            snapshot.batterySaverEnabled || snapshot.batteryFraction <= 0.15) {
            return ManaParallelismDecision(1, "Memory, CPU, or battery pressure")
        }
        if (snapshot.thermalLevel == ManaThermalLevel.WARM ||
            snapshot.availableMemoryFraction < 0.40 || snapshot.cpuLoadFraction >= 0.70 ||
            snapshot.batteryFraction <= 0.25) {
            return ManaParallelismDecision(2.coerceAtMost(hardLimit), "Moderate resource headroom")
        }
        if (snapshot.thermalLevel == ManaThermalLevel.COOL &&
            snapshot.availableMemoryFraction >= 0.65 &&
            snapshot.cpuLoadFraction <= 0.35 &&
            snapshot.batteryFraction >= 0.50 &&
            snapshot.charging) {
            return ManaParallelismDecision(4.coerceAtMost(hardLimit), "High headroom while cool and charging")
        }
        return ManaParallelismDecision(2.coerceAtMost(hardLimit), "Normal conservative mode")
    }
}
