package com.mana.launcher

import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability

/** Read-only, bounded access to the owner's encrypted diary. Every plan is PERSONAL. */
internal class ManaDiarySearchHydraTool(
    private val diary: ManaDiaryService
) : ManaHydraTool {
    override val id: String = "diary.search"
    override val capability = SecurityCapability("owner", "diary.read", SecurityAction.READ)
    override val parallelSafe: Boolean = true

    override fun execute(input: String): String {
        val query = input.trim()
        require(query.isNotEmpty()) { "diary.search requires a non-empty search query" }
        require(query.length <= MAX_QUERY_CHARS) { "diary.search query is too long" }

        val matches = diary.search(query).take(MAX_RESULTS)
        if (matches.isEmpty()) return "Совпадений в дневнике не найдено."
        return matches.joinToString("\n") { entry ->
            val title = clean(entry.title, MAX_FIELD_CHARS)
            val body = clean(entry.body, MAX_FIELD_CHARS)
            val tags = entry.tags.map { clean(it, 80) }.take(8).joinToString(", ")
            "Запись: $title; дата: ${entry.createdAt}; теги: $tags; текст: $body"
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
