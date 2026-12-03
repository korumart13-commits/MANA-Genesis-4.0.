package com.mana.launcher

import com.mana.brain.ManaTaskPlanner
import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaMemoryItem

/** Builds bounded, local-only planner context from explicitly selected safe memory classes. */
internal object ManaPlannerMemoryContext {
    fun from(items: List<ManaMemoryItem>): String? {
        val context = items.asSequence()
            .filter { it.sensitivity == DataSensitivity.PUBLIC || it.sensitivity == DataSensitivity.PERSONAL }
            .take(MAX_ITEMS)
            .joinToString("\n") { item ->
                "[${item.category.take(MAX_CATEGORY_CHARS)}] ${item.content.take(MAX_CONTENT_CHARS)}"
            }
            .take(ManaTaskPlanner.MAX_MEMORY_CONTEXT_CHARS)
        return context.takeIf { it.isNotBlank() }
    }

    private const val MAX_ITEMS = 4
    private const val MAX_CATEGORY_CHARS = 160
    private const val MAX_CONTENT_CHARS = 1_200
}
