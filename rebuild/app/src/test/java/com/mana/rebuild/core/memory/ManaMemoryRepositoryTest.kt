package com.mana.rebuild.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaMemoryRepositoryTest {
    private class FakeStore : ManaMemoryStorage {
        var records: List<ManaMemoryRecord>? = null
        override fun readRecords(): List<ManaMemoryRecord>? = records
        override fun writeRecords(records: List<ManaMemoryRecord>): Boolean {
            this.records = records.toList()
            return true
        }
    }

    private val now = 10_000L
    private fun record(id: String, content: String, expiry: Long? = null) =
        ManaMemoryRecord(id, ManaMemoryRecord.Kind.FACT, content, "user", 100L, 1f, expiry, false)

    @Test fun lexicalSearchRanksMatchingLocalMemories() {
        val store = FakeStore().apply {
            records = listOf(record("1", "Любит синий цвет"), record("2", "Любит синий интерфейс и тёмную тему"))
        }
        val result = ManaMemoryRepository(store).search("синий интерфейс", now)
        assertTrue(result is ManaMemoryRepository.SearchResult.Success)
        assertEquals("2", (result as ManaMemoryRepository.SearchResult.Success).hits.first().record.id)
    }

    @Test fun forgetRemovesOnlySelectedRecord() {
        val store = FakeStore().apply { records = listOf(record("1", "first"), record("2", "second")) }
        val repository = ManaMemoryRepository(store)
        assertTrue(repository.forget("1") is ManaMemoryRepository.Result.Success)
        assertEquals(listOf("2"), store.records!!.map { it.id })
    }

    @Test fun expiredRecordsAreExcludedAndCanBePruned() {
        val store = FakeStore().apply { records = listOf(record("1", "old", 500L), record("2", "new")) }
        val repository = ManaMemoryRepository(store)
        val search = repository.search("old", now)
        assertTrue(search is ManaMemoryRepository.SearchResult.Success)
        assertTrue((search as ManaMemoryRepository.SearchResult.Success).hits.isEmpty())
        assertTrue(repository.pruneExpired(now) is ManaMemoryRepository.Result.Success)
        assertEquals(listOf("2"), store.records!!.map { it.id })
    }

    @Test fun corruptStorageIsReportedInsteadOfAppearingEmpty() {
        val store = object : ManaMemoryStorage {
            override fun readRecords(): List<ManaMemoryRecord>? = error("authentication failed")
            override fun writeRecords(records: List<ManaMemoryRecord>) = false
        }
        val result = ManaMemoryRepository(store).search("query", now)
        assertTrue(result is ManaMemoryRepository.SearchResult.Failure)
    }

    @Test fun trainingCorpusIncludesOnlyExplicitlyApprovedNonExpiredRecords() {
        val store = FakeStore().apply {
            records = listOf(
                record("private", "private fact"),
                record("approved", "approved fact").copy(explicitlyApprovedForTraining = true),
                record("expired", "expired approved fact", 500L).copy(explicitlyApprovedForTraining = true)
            )
        }
        val corpus = ManaMemoryRepository(store).collectApprovedTrainingData(now)
        assertEquals(listOf("approved"), corpus.recordIds)
        assertEquals(listOf("approved fact"), corpus.texts)
    }

    @Test fun trainingConsentMustBeExplicitAndCanBeRevoked() {
        val store = FakeStore().apply { records = listOf(record("1", "private fact")) }
        val repository = ManaMemoryRepository(store)
        repository.setTrainingConsent("1", true)
        assertTrue(store.records!!.single().explicitlyApprovedForTraining)
        repository.setTrainingConsent("1", false)
        assertFalse(store.records!!.single().explicitlyApprovedForTraining)
    }
}
