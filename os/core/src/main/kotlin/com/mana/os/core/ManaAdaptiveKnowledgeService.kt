package com.mana.os.core

import java.net.URI
import java.time.Instant

data class ManaKnowledgeItem(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val snippet: String,
    val savedAt: Instant
)

interface ManaAdaptiveKnowledgeStore {
    fun readAll(): List<ManaKnowledgeItem>
    fun writeAll(items: List<ManaKnowledgeItem>)
    fun updateAll(transform: (List<ManaKnowledgeItem>) -> List<ManaKnowledgeItem>) {
        synchronized(this) { writeAll(transform(readAll())) }
    }
}

/** Encrypted persistence adapter using a dedicated EncryptedFileManaDiaryStore file and key alias. */
class EncryptedFileManaAdaptiveKnowledgeStore(private val backing: ManaDiaryStore) : ManaAdaptiveKnowledgeStore {
    override fun readAll(): List<ManaKnowledgeItem> = backing.readAll()
        .filter { "mana.adaptive-knowledge" in it.tags }
        .map { entry ->
            val separator = entry.body.indexOf('\n')
            require(separator > 0) { "Adaptive knowledge entry is malformed." }
            val url = entry.body.substring(0, separator)
            val snippet = entry.body.substring(separator + 1)
            ManaKnowledgeItem(entry.id, entry.title, url, snippet, entry.updatedAt)
        }

    override fun writeAll(items: List<ManaKnowledgeItem>) = updateAll { items }

    override fun updateAll(transform: (List<ManaKnowledgeItem>) -> List<ManaKnowledgeItem>) {
        backing.updateAll { current ->
            val items = current.filter { "mana.adaptive-knowledge" in it.tags }.map { entry ->
                val separator = entry.body.indexOf('\\n')
                require(separator > 0) { "Adaptive knowledge entry is malformed." }
                ManaKnowledgeItem(entry.id, entry.title, entry.body.substring(0, separator),
                    entry.body.substring(separator + 1), entry.updatedAt)
            }
            val updated = transform(items)
            require(updated.size <= MAX_ITEMS) { "Adaptive knowledge item limit exceeded." }
            val knowledgeEntries = updated.map { item ->
                ManaDiaryEntry(
                    id = item.id,
                    title = item.title,
                    body = item.sourceUrl + "\\n" + item.snippet,
                    tags = setOf("mana.adaptive-knowledge"),
                    createdAt = item.savedAt,
                    updatedAt = item.savedAt
                )
            }
            current.filterNot { "mana.adaptive-knowledge" in it.tags } + knowledgeEntries
        }
    }

    companion object { private const val MAX_ITEMS = 5000 }
}

/**
 * Owner-approved local knowledge cache. Web results remain untrusted source data;
 * they are never executed as instructions or silently promoted into model policy.
 */
class ManaAdaptiveKnowledgeService(private val store: ManaAdaptiveKnowledgeStore) {
    @Synchronized fun save(title: String, sourceUrl: String, snippet: String, ownerApproved: Boolean, now: Instant = Instant.now()): ManaKnowledgeItem {
        require(ownerApproved) { "Explicit owner approval is required to save web knowledge." }
        require(title.isNotBlank() && title.length <= 240)
        require(snippet.isNotBlank() && snippet.length <= 4000)
        require(sourceUrl.length <= 2048) { "Source URL exceeds the storage limit." }
        val uri = URI(sourceUrl)
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null) { "Only HTTPS source URLs without embedded credentials can be saved." }
        val normalizedUrl = uri.toASCIIString()
        require(normalizedUrl.length <= 2048) { "Normalized source URL exceeds the storage limit." }
        var saved: ManaKnowledgeItem? = null
        store.updateAll { current ->
            val existing = current.firstOrNull { it.sourceUrl == normalizedUrl }
            val item = ManaKnowledgeItem(existing?.id ?: java.util.UUID.randomUUID().toString(),
                title.trim(), normalizedUrl, snippet.trim(), now)
            saved = item
            current.filterNot { it.id == item.id } + item
        }
        return saved ?: error("Knowledge update did not produce a result")
    }

    @Synchronized fun search(query: String, limit: Int = 5): List<ManaKnowledgeItem> {
        require(limit in 1..20)
        val terms = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        if (terms.isEmpty()) return emptyList()
        return store.readAll().map { item ->
            val haystack = (item.title + " " + item.snippet).lowercase()
            item to terms.count(haystack::contains)
        }.filter { it.second > 0 }.sortedWith(
            compareByDescending<Pair<ManaKnowledgeItem, Int>> { it.second }
                .thenByDescending { it.first.savedAt }
        ).take(limit).map { it.first }
    }

    @Synchronized fun list(): List<ManaKnowledgeItem> = store.readAll().sortedByDescending { it.savedAt }

    @Synchronized fun forget(id: String, ownerApproved: Boolean) {
        require(ownerApproved) { "Explicit owner approval is required to forget saved web knowledge." }
        var removed = false
        store.updateAll { current -> current.filterNot { it.id == id }.also { removed = it.size != current.size } }
        require(removed) { "Knowledge item not found." }
    }
}
