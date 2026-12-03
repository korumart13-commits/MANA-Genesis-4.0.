package com.mana.launcher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import com.mana.os.core.ManaResourceSnapshot
import com.mana.os.core.ManaResourceSnapshotProvider
import com.mana.os.core.ManaThermalLevel
import kotlin.math.max

/**
 * Read-only Android telemetry adapter. CPU value is this app process' recent
 * CPU consumption normalized by available cores, not a claim about total device CPU.
 * First sample and telemetry failures fail closed to a single worker.
 */
class ManaAndroidResourceSnapshotProvider(context: Context) : ManaResourceSnapshotProvider {
    private val appContext = context.applicationContext
    @Volatile private var previousWallMs: Long = 0L
    @Volatile private var previousCpuMs: Long = 0L

    override fun current(): ManaResourceSnapshot {
        return try {
            val memory = ManaResourceGovernor.snapshot(appContext)
            val totalRam = memory.totalRamMb.coerceAtLeast(1L)
            val freeFraction = (memory.availableRamMb.toDouble() / totalRam).coerceIn(0.0, 1.0)
            val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val thermal = readThermalLevel(power)
            val battery = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryFraction = if (level >= 0 && scale > 0) {
                (level.toDouble() / scale.toDouble()).coerceIn(0.0, 1.0)
            } else 0.0
            val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL

            ManaResourceSnapshot(
                availableMemoryFraction = freeFraction,
                cpuLoadFraction = readProcessCpuFraction(),
                thermalLevel = thermal,
                batterySaverEnabled = power.isPowerSaveMode,
                batteryFraction = batteryFraction,
                charging = charging
            )
        } catch (_: Exception) {
            ManaResourceSnapshot(
                availableMemoryFraction = 0.0,
                cpuLoadFraction = 1.0,
                thermalLevel = ManaThermalLevel.UNKNOWN,
                batterySaverEnabled = true,
                batteryFraction = 0.0,
                charging = false
            )
        }
    }

    private fun readThermalLevel(power: PowerManager): ManaThermalLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ManaThermalLevel.UNKNOWN
        return thermalLevelForStatus(power.currentThermalStatus)
    }

    internal fun thermalLevelForStatus(status: Int): ManaThermalLevel = when (status) {
        PowerManager.THERMAL_STATUS_NONE,
        PowerManager.THERMAL_STATUS_LIGHT -> ManaThermalLevel.COOL
        PowerManager.THERMAL_STATUS_MODERATE -> ManaThermalLevel.WARM
        PowerManager.THERMAL_STATUS_SEVERE -> ManaThermalLevel.HOT
        PowerManager.THERMAL_STATUS_CRITICAL,
        PowerManager.THERMAL_STATUS_EMERGENCY,
        PowerManager.THERMAL_STATUS_SHUTDOWN -> ManaThermalLevel.CRITICAL
        else -> ManaThermalLevel.UNKNOWN
    }

    private fun readProcessCpuFraction(): Double {
        val wallNow = SystemClock.elapsedRealtime()
        val cpuNow = Process.getElapsedCpuTime()
        val wallBefore = previousWallMs
        val cpuBefore = previousCpuMs
        previousWallMs = wallNow
        previousCpuMs = cpuNow
        if (wallBefore <= 0L || cpuBefore < 0L || wallNow <= wallBefore) return 1.0
        val wallDelta = (wallNow - wallBefore).toDouble()
        val cpuDelta = max(0L, cpuNow - cpuBefore).toDouble()
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return (cpuDelta / (wallDelta * cores)).coerceIn(0.0, 1.0)
    }
}
