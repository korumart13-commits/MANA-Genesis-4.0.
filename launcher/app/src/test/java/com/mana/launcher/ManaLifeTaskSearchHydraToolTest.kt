package com.mana.launcher

import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaLifeTaskStore
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaLifeTaskSearchHydraToolTest {
    private class MemoryTaskStore : ManaLifeTaskStore {
        private var tasks = emptyList<ManaLifeTask>()
        override fun readAll(): List<ManaLifeTask> = tasks.toList()
        override fun writeAll(tasks: List<ManaLifeTask>) { this.tasks = tasks.toList() }
    }

    @Test
    fun returnsOnlyMatchingPendingTasksAndMarksConfirmationRequirement() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        manager.add("Подготовить MANA релиз", Instant.parse("2026-12-05T10:00:00Z"), requiresConfirmation = true)
        val completed = manager.add("Старая MANA задача")
        manager.complete(completed.id, approvedByUser = true)
        manager.add("Купить продукты")

        val result = ManaLifeTaskSearchHydraTool(manager).execute("mana")

        assertTrue(result.contains("Подготовить MANA релиз"))
        assertTrue(result.contains("требует подтверждения владельца"))
        assertTrue(!result.contains("Старая MANA задача"))
        assertTrue(!result.contains("Купить продукты"))
    }

    @Test
    fun rejectsBlankAndOversizedQueries() {
        val tool = ManaLifeTaskSearchHydraTool(ManaLifeManagerService())
        assertThrows(IllegalArgumentException::class.java) { tool.execute("  ") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("x".repeat(ManaLifeTaskSearchHydraTool.MAX_QUERY_CHARS + 1))
        }
    }

    @Test
    fun outputIsBoundedAndControlCharactersAreSanitized() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        repeat(8) { index -> manager.add("task-$index " + "x".repeat(900) + "\nsecret") }

        val result = ManaLifeTaskSearchHydraTool(manager).execute("task")

        assertTrue(result.length <= ManaLifeTaskSearchHydraTool.MAX_OUTPUT_CHARS)
        assertTrue(result.lines().size <= ManaLifeTaskSearchHydraTool.MAX_RESULTS)
        assertTrue(!result.contains("\nsecret"))
    }

    @Test
    fun usesNarrowReadCapabilityAndIsParallelSafe() {
        val tool = ManaLifeTaskSearchHydraTool(ManaLifeManagerService())
        assertEquals("life.tasks.search", tool.id)
        assertEquals("life.tasks.read", tool.capability.resource)
        assertEquals(com.mana.os.core.SecurityAction.READ, tool.capability.action)
        assertEquals(true, tool.parallelSafe)
    }
}
