package com.mana.launcher

import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability

/**
 * Bounded, read-only view of pending Life Manager tasks.
 * Task titles are PERSONAL data and are only returned through an owner-approved Shogun plan.
 */
internal class ManaLifeTaskSearchHydraTool(
    private val lifeManager: ManaLifeManagerService
) : ManaHydraTool {
    override val id: String = "life.tasks.search"
    override val capability = SecurityCapability("owner", "life.tasks.read", SecurityAction.READ)
    override val parallelSafe: Boolean = true

    override fun execute(input: String): String {
        val query = input.trim()
        require(query.isNotEmpty()) { "life.tasks.search requires a non-empty search query" }
        require(query.length <= MAX_QUERY_CHARS) { "life.tasks.search query is too long" }

        val matches = lifeManager.list(includeCompleted = false)
            .filter { it.title.contains(query, ignoreCase = true) }
            .take(MAX_RESULTS)
        if (matches.isEmpty()) return "Подходящих незавершённых задач Life Manager не найдено."

        return matches.joinToString("\n") { task ->
            val due = task.dueAt?.toString() ?: "срок не задан"
            val confirmation = if (task.requiresConfirmation) "требует подтверждения владельца" else "без дополнительного подтверждения"
            "Задача: ${clean(task.title, MAX_FIELD_CHARS)}; срок: $due; статус: не завершена; действие: $confirmation"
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
