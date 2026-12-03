package com.mana.launcher

import com.mana.brain.ManaPlanStep
import com.mana.brain.ManaTaskPlan
import com.mana.os.core.ManaDiaryEntry
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaDiaryStore
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ManaTaskPlanRepositoryTest {
    private class MemoryDiaryStore : ManaDiaryStore {
        private var entries = emptyList<ManaDiaryEntry>()
        override fun readAll(): List<ManaDiaryEntry> = entries.toList()
        override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
    }

    private fun plan(id: String, summary: String, completed: Boolean = false) = ManaTaskPlan(
        id = id,
        originalTask = "Подготовить задачу",
        summary = summary,
        steps = listOf(ManaPlanStep("step-1", "Подготовить", "Проверить исходные данные", 1, completed = completed)),
        risks = emptyList(),
        totalEstimateDays = 1,
        deadlineDays = null,
        deadlineAssessment = "Срок не задан",
        assumptions = emptyList(),
        provider = "mana-rule-engine",
        local = true,
        createdAt = Instant.parse("2026-12-03T00:00:00Z").toString()
    )

    @Test
    fun savesAndRestoresPlanFromDiaryStore() {
        val repository = ManaTaskPlanRepository(ManaDiaryService(MemoryDiaryStore()))
        val original = plan("plan-a", "Первый план")

        repository.save(original)

        assertEquals(original, repository.latest())
    }

    @Test
    fun updatesExistingPlanInsteadOfCreatingDuplicate() {
        val diaryStore = MemoryDiaryStore()
        val diary = ManaDiaryService(diaryStore)
        val repository = ManaTaskPlanRepository(diary)

        repository.save(plan("plan-a", "Черновик"))
        repository.save(plan("plan-a", "Обновлённый план", completed = true))

        assertEquals("Обновлённый план", repository.latest()?.summary)
        assertEquals(1, diary.search("").count { "mana:planner-plan" in it.tags })
        assertEquals(true, repository.latest()?.steps?.single()?.completed)
    }

    @Test
    fun latestReturnsNullWhenNoPlansExist() {
        val repository = ManaTaskPlanRepository(ManaDiaryService(MemoryDiaryStore()))
        assertNull(repository.latest())
    }
}
