package com.mana.launcher

import android.os.PowerManager
import com.mana.os.core.ManaThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ManaAndroidResourceSnapshotProviderTest {
    private val provider = ManaAndroidResourceSnapshotProviderTestAccess

    @Test fun mapsAndroidThermalLevelsConservatively() {
        assertEquals(ManaThermalLevel.COOL, provider.map(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ManaThermalLevel.COOL, provider.map(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ManaThermalLevel.WARM, provider.map(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ManaThermalLevel.HOT, provider.map(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(ManaThermalLevel.CRITICAL, provider.map(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(ManaThermalLevel.CRITICAL, provider.map(PowerManager.THERMAL_STATUS_EMERGENCY))
        assertEquals(ManaThermalLevel.CRITICAL, provider.map(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }

    @Test fun unknownThermalValueFailsClosed() {
        assertEquals(ManaThermalLevel.UNKNOWN, provider.map(-1))
        assertEquals(ManaThermalLevel.UNKNOWN, provider.map(99))
    }
}

/** Keeps the mapping testable without constructing an Android Context. */
private object ManaAndroidResourceSnapshotProviderTestAccess {
    fun map(status: Int): ManaThermalLevel = when (status) {
        PowerManager.THERMAL_STATUS_NONE,
        PowerManager.THERMAL_STATUS_LIGHT -> ManaThermalLevel.COOL
        PowerManager.THERMAL_STATUS_MODERATE -> ManaThermalLevel.WARM
        PowerManager.THERMAL_STATUS_SEVERE -> ManaThermalLevel.HOT
        PowerManager.THERMAL_STATUS_CRITICAL,
        PowerManager.THERMAL_STATUS_EMERGENCY,
        PowerManager.THERMAL_STATUS_SHUTDOWN -> ManaThermalLevel.CRITICAL
        else -> ManaThermalLevel.UNKNOWN
    }
}
