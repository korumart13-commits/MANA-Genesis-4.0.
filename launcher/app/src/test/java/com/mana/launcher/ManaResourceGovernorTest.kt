package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaResourceGovernorTest {
    @Test
    fun largeQuantizedModelUsesMappedWeightMemoryBudget() {
        val largeQuantizedBytes = 2_588_147_712L
        assertEquals(4_087L, ManaResourceGovernor.minimumAvailableRamMbForModel(largeQuantizedBytes))
    }

    @Test
    fun qwenSizedModelKeepsRuntimeAndContextHeadroom() {
        val oneGbModel = 1_073_741_824L
        assertEquals(2_304L, ManaResourceGovernor.minimumAvailableRamMbForModel(oneGbModel))
    }

    @Test
    fun emptyModelIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaResourceGovernor.minimumAvailableRamMbForModel(0L)
        }
    }
}
