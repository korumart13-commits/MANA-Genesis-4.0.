package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability

/**
 * Bounded, read-only access to the owner's local encrypted memory.
 * Calls are PERSONAL and still require the Shogun one-time owner approval gate.
 */
internal class ManaMemorySearchHydraTool(
    private val memory: ManaMemoryService
) : ManaHydraTool {
    override val id: String = "memory.search"
    override val capability = SecurityCapability("owner", "memory.read", SecurityAction.READ)
    override val parallelSafe: Boolean = true

    override fun execute(input: String): String {
        val query = input.trim()
        require(query.isNotEmpty()) { "memory.search requires a non-empty search query" }
        require(query.length <= MAX_QUERY_CHARS) { "memory.search query is too long" }

        val matches = memory.recall(query)
            .filter { it.sensitivity == DataSensitivity.PUBLIC || it.sensitivity == DataSensitivity.PERSONAL }
            .take(MAX_RESULTS)
        if (matches.isEmpty()) return "Совпадений в локальной памяти не найдено."

        return matches.joinToString("\n") { item ->
            val category = clean(item.category, MAX_FIELD_CHARS)
            val content = clean(item.content, MAX_FIELD_CHARS)
            "Категория: $category; дата: ${item.createdAt}; запись: $content"
        }.take(MAX_OUTPUT_CHARS)
    }

    private fun clean(value: String, limit: Int): String =
        value.replace(Regex("[\\r\\n\\t\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .take(limit)

    companion object {
        const val MAX_QUERY_CHARS = 200
        const val MAX_RESULTS = 5
        const val MAX_FIELD_CHARS = 500
        const val MAX_OUTPUT_CHARS = 3_500
    }
}
