package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ManaAdaptiveParallelismPolicyTest {
    private val policy = ManaAdaptiveParallelismPolicy()

    @Test fun unknownOrHotThermalStateUsesOneWorker() {
        for (thermal in listOf(ManaThermalLevel.UNKNOWN, ManaThermalLevel.HOT, ManaThermalLevel.SEVERE, ManaThermalLevel.CRITICAL)) {
            val decision = policy.decide(ManaResourceSnapshot(0.9, 0.1, thermal, charging = true))
            assertEquals(1, decision.workers)
        }
    }

    @Test fun batterySaverAndResourcePressureReduceConcurrency() {
        assertEquals(1, policy.decide(ManaResourceSnapshot(0.8, 0.2, ManaThermalLevel.COOL, batterySaverEnabled = true)).workers)
        assertEquals(1, policy.decide(ManaResourceSnapshot(0.1, 0.2, ManaThermalLevel.COOL)).workers)
        assertEquals(1, policy.decide(ManaResourceSnapshot(0.8, 0.9, ManaThermalLevel.COOL)).workers)
        assertEquals(1, policy.decide(ManaResourceSnapshot(0.8, 0.2, ManaThermalLevel.COOL, batteryFraction = 0.1)).workers)
    }

    @Test fun excellentHeadroomAllowsAtMostFourWorkers() {
        val decision = policy.decide(ManaResourceSnapshot(0.8, 0.2, ManaThermalLevel.COOL, batteryFraction = 0.9, charging = true))
        assertEquals(4, decision.workers)
    }

    @Test fun hardLimitCannotBeExceeded() {
        val limited = ManaAdaptiveParallelismPolicy(hardLimit = 2)
        assertEquals(2, limited.decide(ManaResourceSnapshot(0.9, 0.1, ManaThermalLevel.COOL, batteryFraction = 0.9, charging = true)).workers)
    }

    @Test fun validatesSnapshotRanges() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            ManaResourceSnapshot(1.1, 0.2, ManaThermalLevel.COOL)
        }
    }
}
