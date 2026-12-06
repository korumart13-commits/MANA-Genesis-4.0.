package com.mana.launcher

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class ManaInferencePerformancePolicyTest {
    private val gib = 1024L * 1024L * 1024L

    @Test fun eightCoreEightGiBDeviceCanUseAllEightThreadsWhenCool() {
        assertEquals(8, ManaInferencePerformancePolicy.selectCpuThreads(8, 8L * gib, PowerManager.THERMAL_STATUS_NONE))
    }

    @Test fun moderateThermalStateReducesCpuPressure() {
        assertEquals(7, ManaInferencePerformancePolicy.selectCpuThreads(8, 8L * gib, PowerManager.THERMAL_STATUS_MODERATE))
    }

    @Test fun severeThermalStateCapsThreadsAtFour() {
        assertEquals(4, ManaInferencePerformancePolicy.selectCpuThreads(8, 8L * gib, PowerManager.THERMAL_STATUS_SEVERE))
    }

    @Test fun criticalThermalStateCapsThreadsAtTwo() {
        assertEquals(2, ManaInferencePerformancePolicy.selectCpuThreads(8, 8L * gib, PowerManager.THERMAL_STATUS_CRITICAL))
    }

    @Test fun lowerMemoryDeviceGetsSmallerBudget() {
        assertEquals(4, ManaInferencePerformancePolicy.selectCpuThreads(8, 4L * gib, PowerManager.THERMAL_STATUS_NONE))
    }

    @Test fun singleCoreDeviceNeverGetsZeroThreads() {
        assertEquals(1, ManaInferencePerformancePolicy.selectCpuThreads(1, gib, PowerManager.THERMAL_STATUS_NONE))
    }
}
