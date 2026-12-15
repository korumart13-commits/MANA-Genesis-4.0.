package com.mana.nativeworld.memory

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
    data class TrainingCorpus(val recordIds: List<String>, val texts: List<String>)
    sealed class SearchResult {
        data class Success(val hits: List<SearchHit>) : SearchResult()
        data class Failure(val reason: String) : SearchResult()
    }

    @Synchronized
    fun remember(record: ManaMemoryRecord): Result = safely {
        val records = store.readRecords().orEmpty()
        if (records.any { it.id == record.id }) return@safely Result.Failure("Memory ID already exists")
        val retained = records.toMutableList()
        if (retained.size >= ManaMemoryCodec.MAX_RECORDS) {
            // Preserve durable facts, preferences, and documents. Reclaim the oldest
            // transient conversation first, then the oldest observation if necessary.
            val victim = retained.indices
                .filter { retained[it].kind == ManaMemoryRecord.Kind.SESSION || retained[it].kind == ManaMemoryRecord.Kind.EVENT }
                .minWithOrNull(
                    compareBy<Int> { if (retained[it].kind == ManaMemoryRecord.Kind.SESSION) 0 else 1 }
                        .thenBy { retained[it].createdAtEpochMs }
                ) ?: return@safely Result.Failure("Memory capacity reached: durable records are protected")
            retained.removeAt(victim)
        }
        if (store.writeRecords(retained + record)) Result.Success else Result.Failure("Unable to persist memory")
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
                val phraseBonus = if (record.content.contains(query.trim(), ignoreCase = true)) 4 else 0
                val ageDays = ((nowEpochMs - record.createdAtEpochMs).coerceAtLeast(0L) / 86_400_000L).toInt()
                val recencyBonus = when {
                    ageDays <= 1 -> 3
                    ageDays <= 7 -> 2
                    ageDays <= 30 -> 1
                    else -> 0
                }
                val confidenceBonus = (record.confidence.coerceIn(0f, 1f) * 2f).toInt()
                val kindBonus = when (record.kind) {
                    ManaMemoryRecord.Kind.FACT -> 6
                    ManaMemoryRecord.Kind.PREFERENCE -> 5
                    ManaMemoryRecord.Kind.DOCUMENT -> 3
                    ManaMemoryRecord.Kind.EVENT -> 0
                    ManaMemoryRecord.Kind.SESSION -> -2
                }
                SearchHit(record, overlap * 2 + phraseBonus + recencyBonus + confidenceBonus + kindBonus)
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

    /**
     * Deletes every record whose content contains the exact requested phrase.
     * Unlike ranked search, this scans the complete store so old matches cannot be
     * hidden beyond a result limit.
     */
    @Synchronized
    fun forgetMatching(phrase: String): Result = safely {
        val needle = phrase.trim()
        require(needle.length >= 2) { "Deletion phrase is too short" }
        val records = store.readRecords() ?: return@safely Result.Missing
        val remaining = records.filterNot { it.content.contains(needle, ignoreCase = true) }
        if (remaining.size == records.size) return@safely Result.Missing
        if (store.writeRecords(remaining)) Result.Success else Result.Failure("Unable to persist matching memory deletion")
    }

    @Synchronized
    fun pruneExpired(nowEpochMs: Long): Result = safely {
        val records = store.readRecords() ?: return@safely Result.Missing
        val remaining = records.filterNot { it.isExpired(nowEpochMs) }
        if (remaining.size == records.size) return@safely Result.Success
        if (store.writeRecords(remaining)) Result.Success else Result.Failure("Unable to persist memory cleanup")
    }

    /**
     * Returns only records with explicit per-record training consent that have not expired.
     * This is an in-memory selection result; callers must still obtain approval before exporting
     * or sending it to any external training system.
     */
    @Synchronized
    fun collectApprovedTrainingData(nowEpochMs: Long, limit: Int = 100): TrainingCorpus {
        require(limit in 1..ManaMemoryCodec.MAX_RECORDS) { "Invalid training data limit" }
        val records = store.readRecords().orEmpty()
        val eligible = records.asSequence()
            .filter { it.isEligibleForTraining(nowEpochMs) }
            .sortedBy { it.createdAtEpochMs }
            .take(limit)
            .toList()
        return TrainingCorpus(eligible.map { it.id }, eligible.map { it.content })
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
