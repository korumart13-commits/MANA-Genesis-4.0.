package com.mana.launcher

import android.os.PowerManager
import com.mana.os.core.ManaThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ManaAndroidResourceSnapshotProviderTest {
    @Test fun mapsAndroidThermalLevelsConservatively() {
        assertEquals(ManaThermalLevel.COOL, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ManaThermalLevel.COOL, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ManaThermalLevel.WARM, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ManaThermalLevel.HOT, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(ManaThermalLevel.CRITICAL, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(ManaThermalLevel.CRITICAL, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_EMERGENCY))
        assertEquals(ManaThermalLevel.CRITICAL, manaThermalLevelForStatus(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }

    @Test fun unknownThermalValueFailsClosed() {
        assertEquals(ManaThermalLevel.UNKNOWN, manaThermalLevelForStatus(-1))
        assertEquals(ManaThermalLevel.UNKNOWN, manaThermalLevelForStatus(99))
    }
}
