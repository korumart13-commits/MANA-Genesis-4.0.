package com.mana.launcher

import com.mana.os.core.ManaThermalSeverity
import org.junit.Assert.assertEquals
import org.junit.Test

class ManaAndroidResourceSnapshotProviderTest {
    @Test
    fun mapsAndroidThermalLevelsToMANASeverity() {
        assertEquals(
            listOf(
                ManaThermalSeverity.NONE,
                ManaThermalSeverity.LIGHT,
                ManaThermalSeverity.MODERATE,
                ManaThermalSeverity.SEVERE,
                ManaThermalSeverity.CRITICAL,
                ManaThermalSeverity.EMERGENCY,
                ManaThermalSeverity.SHUTDOWN
            ),
            (0..6).map(ManaAndroidResourceSnapshotProvider::thermalSeverityFromPlatformStatus)
        )
    }

    @Test
    fun unknownThermalLevelUsesConservativeModerateState() {
        assertEquals(
            ManaThermalSeverity.MODERATE,
            ManaAndroidResourceSnapshotProvider.thermalSeverityFromPlatformStatus(-1)
        )
        assertEquals(
            ManaThermalSeverity.MODERATE,
            ManaAndroidResourceSnapshotProvider.thermalSeverityFromPlatformStatus(99)
        )
    }
}
