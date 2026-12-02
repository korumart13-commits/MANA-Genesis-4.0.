package com.mana.rebuild.core.memory

/**
 * Small local repository over encrypted storage.
 * Search is lexical v1 (not semantic); ranking is deterministic and offline.
 */
class ManaMemoryRepository(private val store: ManaMemoryStorage) {
    sealed class Result {
        data object Success : Result()
        data object Missing : Result()
        data class Failure(val reason: String) : Result()
    }

    data class SearchHit(val record: ManaMemoryRecord, val score: Int)
    sealed class SearchResult {
        data class Success(val hits: List<SearchHit>) : SearchResult()
        data class Failure(val reason: String) : SearchResult()
    }

    @Synchronized
    fun remember(record: ManaMemoryRecord): Result = safely {
        val records = store.readRecords().orEmpty()
        if (records.any { it.id == record.id }) return@safely Result.Failure("Memory ID already exists")
        if (records.size >= ManaMemoryCodec.MAX_RECORDS) return@safely Result.Failure("Memory capacity reached")
        if (store.writeRecords(records + record)) Result.Success else Result.Failure("Unable to persist memory")
    }

    @Synchronized
    fun search(query: String, nowEpochMs: Long, limit: Int = 20): SearchResult {
        require(query.isNotBlank()) { "Search query must not be blank" }
        require(limit in 1..100) { "Invalid search limit" }
        val records = try { store.readRecords().orEmpty() } catch (e: Exception) {
            return SearchResult.Failure(e.message ?: "Unable to read memory")
        }
        val queryTerms = terms(query)
        if (queryTerms.isEmpty()) return SearchResult.Success(emptyList())
        val hits = records.asSequence()
            .filterNot { it.isExpired(nowEpochMs) }
            .map { record ->
                val searchable = terms(record.content + " " + record.source + " " + record.kind.name)
                val overlap = queryTerms.count { it in searchable }
                val phraseBonus = if (record.content.contains(query.trim(), ignoreCase = true)) 3 else 0
                SearchHit(record, overlap + phraseBonus)
            }
            .filter { it.score > 0 }
            .sortedWith(compareByDescending<SearchHit> { it.score }.thenByDescending { it.record.createdAtEpochMs })
            .take(limit)
            .toList()
        return SearchResult.Success(hits)
    }

    @Synchronized
    fun forget(id: String): Result = safely {
        val records = store.readRecords() ?: return@safely Result.Missing
        val remaining = records.filterNot { it.id == id }
        if (remaining.size == records.size) return@safely Result.Missing
        if (store.writeRecords(remaining)) Result.Success else Result.Failure("Unable to persist memory deletion")
    }

    @Synchronized
    fun pruneExpired(nowEpochMs: Long): Result = safely {
        val records = store.readRecords() ?: return@safely Result.Missing
        val remaining = records.filterNot { it.isExpired(nowEpochMs) }
        if (remaining.size == records.size) return@safely Result.Success
        if (store.writeRecords(remaining)) Result.Success else Result.Failure("Unable to persist memory cleanup")
    }

    @Synchronized
    fun setTrainingConsent(id: String, approved: Boolean): Result = safely {
        val records = store.readRecords() ?: return@safely Result.Missing
        val index = records.indexOfFirst { it.id == id }
        if (index < 0) return@safely Result.Missing
        val updated = records.toMutableList()
        updated[index] = updated[index].copy(explicitlyApprovedForTraining = approved)
        if (store.writeRecords(updated)) Result.Success else Result.Failure("Unable to persist consent change")
    }

    private inline fun safely(action: () -> Result): Result =
        try { action() } catch (e: Exception) { Result.Failure(e.message ?: "Memory operation failed") }

    private fun terms(value: String): Set<String> =
        value.lowercase(java.util.Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .toSet()
}
