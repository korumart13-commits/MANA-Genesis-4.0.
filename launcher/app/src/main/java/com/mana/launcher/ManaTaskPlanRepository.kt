package com.mana.launcher

import com.google.gson.Gson
import com.mana.brain.ManaTaskPlan
import com.mana.os.core.ManaDiaryService
import java.time.Instant

/**
 * Stores planner output in a dedicated AES-GCM-backed diary store.
 * Plan content is never written to plain SharedPreferences.
 */
class ManaTaskPlanRepository(
    private val store: ManaDiaryService,
    private val gson: Gson = Gson()
) {
    @Synchronized
    fun save(plan: ManaTaskPlan) {
        val planTag = PLAN_ID_PREFIX + plan.id
        val existing = store.search("").firstOrNull { entry ->
            PLAN_TAG in entry.tags && planTag in entry.tags
        }
        val body = gson.toJson(plan)
        val tags = setOf(PLAN_TAG, planTag)
        if (existing == null) {
            val createdAt = runCatching { Instant.parse(plan.createdAt) }.getOrDefault(Instant.now())
            store.create(PLAN_TITLE, body, tags, createdAt)
        } else {
            store.update(existing.id, PLAN_TITLE, body, tags, Instant.now())
        }
    }

    @Synchronized
    fun latest(): ManaTaskPlan? {
        val entries = store.search("")
            .filter { PLAN_TAG in it.tags }
            .sortedByDescending { it.updatedAt }
        for (entry in entries) {
            val plan = runCatching { gson.fromJson(entry.body, ManaTaskPlan::class.java) }.getOrNull()
            if (plan != null && plan.id.isNotBlank()) return plan
        }
        return null
    }

    companion object {
        private const val PLAN_TAG = "mana:planner-plan"
        private const val PLAN_ID_PREFIX = "plan-id:"
        private const val PLAN_TITLE = "MANA Planner plan"
    }
}
