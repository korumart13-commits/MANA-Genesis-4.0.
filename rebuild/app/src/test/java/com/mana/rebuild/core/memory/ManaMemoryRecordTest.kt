package com.mana.rebuild.core.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaMemoryRecordTest {
    private fun record(
        approved: Boolean = false,
        expiry: Long? = null
    ) = ManaMemoryRecord(
        id = "memory-1",
        kind = ManaMemoryRecord.Kind.PREFERENCE,
        content = "Use Russian language",
        source = "user-confirmed",
        createdAtEpochMs = 100L,
        confidence = 1f,
        expiresAtEpochMs = expiry,
        explicitlyApprovedForTraining = approved
    )

    @Test fun personalMemoryIsNotTrainingDataByDefault() {
        assertFalse(record().isEligibleForTraining(nowEpochMs = 200L))
    }

    @Test fun explicitApprovalIsRequiredForTrainingEligibility() {
        assertTrue(record(approved = true).isEligibleForTraining(nowEpochMs = 200L))
    }

    @Test fun expiredMemoryCannotEnterTrainingSet() {
        val expired = record(approved = true, expiry = 150L)
        assertTrue(expired.isExpired(nowEpochMs = 150L))
        assertFalse(expired.isEligibleForTraining(nowEpochMs = 150L))
    }

    @Test fun rejectsInvalidConfidenceAndExpiry() {
        assertThrows(IllegalArgumentException::class.java) {
            record().copy(confidence = Float.NaN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            record(expiry = 100L)
        }
    }
}
