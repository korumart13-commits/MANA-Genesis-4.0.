package com.mana.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * Selects a bounded CPU budget for local inference using the device's real core,
 * memory and Android thermal state. It never changes CPU frequencies or bypasses
 * Android power/thermal management.
 */
internal object ManaInferencePerformancePolicy {
    fun selectCpuThreads(context: Context, availableProcessors: Int): Int {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val totalMemory = memoryInfo.totalMem.takeIf { it > 0L } ?: Runtime.getRuntime().maxMemory()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { powerManager?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        return selectCpuThreads(availableProcessors, totalMemory, thermalStatus)
    }

    internal fun selectCpuThreads(
        availableProcessors: Int,
        totalMemoryBytes: Long,
        thermalStatus: Int
    ): Int {
        val cores = availableProcessors.coerceAtLeast(1)
        val gib = 1024L * 1024L * 1024L
        val memoryBound = when {
            totalMemoryBytes >= 7L * gib -> 8
            totalMemoryBytes >= 5L * gib -> 6
            totalMemoryBytes >= 3L * gib -> 4
            else -> 2
        }
        val coreBound = when {
            cores >= 8 -> 8
            cores >= 6 -> 6
            cores >= 4 -> 4
            else -> cores
        }
        val normalBudget = minOf(cores, memoryBound, coreBound).coerceAtLeast(1)
        return when (thermalStatus) {
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> minOf(normalBudget, 2).coerceAtLeast(1)
            PowerManager.THERMAL_STATUS_SEVERE -> minOf(normalBudget, 4).coerceAtLeast(1)
            PowerManager.THERMAL_STATUS_MODERATE -> (normalBudget - 1).coerceAtLeast(1)
            else -> normalBudget
        }
    }
}
