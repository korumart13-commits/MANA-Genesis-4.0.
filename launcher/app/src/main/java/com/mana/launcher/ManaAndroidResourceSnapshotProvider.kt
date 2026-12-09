package com.mana.launcher

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.mana.os.core.ManaResourceSnapshot
import com.mana.os.core.ManaResourceSnapshotProvider
import com.mana.os.core.ManaThermalSeverity
import java.time.Instant

/**
 * Supplies live Android telemetry to the model-independent MANA resource governor.
 *
 * Only CPU is advertised initially. GPU/NPU are intentionally omitted until a native
 * backend has been built and measured on the exact device; a chipset name is not proof
 * that a usable inference accelerator is available.
 */
class ManaAndroidResourceSnapshotProvider(
    context: Context
) : ManaResourceSnapshotProvider {
    private val appContext = context.applicationContext

    override fun readSnapshot(): ManaResourceSnapshot {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)

        val batteryManager = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val reportedBattery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val batteryPercent = reportedBattery.takeIf { it in 0..100 } ?: 0
        val isCharging = runCatching { batteryManager.isCharging }.getOrDefault(false)

        val thermalSeverity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            thermalSeverityFromPlatformStatus(powerManager.currentThermalStatus)
        } else {
            // Thermal telemetry is unavailable on older Android releases; use a
            // conservative reduced mode rather than pretending the device is cool.
            ManaThermalSeverity.MODERATE
        }

        return ManaResourceSnapshot(
            totalMemoryBytes = memory.totalMem.coerceAtLeast(1L),
            availableMemoryBytes = memory.availMem.coerceIn(0L, memory.totalMem.coerceAtLeast(1L)),
            cpuCoreCount = Runtime.getRuntime().availableProcessors().coerceIn(1, 256),
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            thermalSeverity = thermalSeverity,
            supportedAccelerators = emptySet(),
            capturedAt = Instant.now()
        )
    }

    companion object {
        internal fun thermalSeverityFromPlatformStatus(status: Int): ManaThermalSeverity =
            when (status) {
                0 -> ManaThermalSeverity.NONE
                1 -> ManaThermalSeverity.LIGHT
                2 -> ManaThermalSeverity.MODERATE
                3 -> ManaThermalSeverity.SEVERE
                4 -> ManaThermalSeverity.CRITICAL
                5 -> ManaThermalSeverity.EMERGENCY
                6 -> ManaThermalSeverity.SHUTDOWN
                else -> ManaThermalSeverity.MODERATE
            }
    }
}
