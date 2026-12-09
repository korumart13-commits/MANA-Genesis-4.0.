package com.mana.rebuild.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaMemoryCodecTest {
    private fun record(id: String = "r1") = ManaMemoryRecord(
        id = id,
        kind = ManaMemoryRecord.Kind.PREFERENCE,
        content = "Предпочитает русский язык",
        source = "user-confirmed",
        createdAtEpochMs = 100L,
        confidence = 0.9f,
        expiresAtEpochMs = 500L,
        explicitlyApprovedForTraining = false
    )

    @Test fun roundTripsUtf8AndAllFields() {
        val original = listOf(record(), record("r2").copy(kind = ManaMemoryRecord.Kind.EVENT))
        assertEquals(original, ManaMemoryCodec.decode(ManaMemoryCodec.encode(original)))
    }

    @Test fun emptyStoreRoundTrips() {
        assertTrue(ManaMemoryCodec.decode(ManaMemoryCodec.encode(emptyList())).isEmpty())
    }

    @Test fun rejectsDuplicateIds() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaMemoryCodec.decode(ManaMemoryCodec.encode(listOf(record(), record())))
        }
    }

    @Test fun rejectsTrailingBytes() {
        val encoded = ManaMemoryCodec.encode(listOf(record())) + byteArrayOf(1)
        assertThrows(IllegalArgumentException::class.java) { ManaMemoryCodec.decode(encoded) }
    }

    @Test fun personalDataDoesNotBecomeTrainingDataDuringSerialization() {
        val restored = ManaMemoryCodec.decode(ManaMemoryCodec.encode(listOf(record()))).single()
        assertFalse(restored.explicitlyApprovedForTraining)
        assertFalse(restored.isEligibleForTraining(200L))
    }
}
