package com.mana.launcher

import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaLifeTaskStore
import com.mana.os.core.SecurityAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaLifeTaskCompleteHydraToolTest {
    private class MemoryTaskStore : ManaLifeTaskStore {
        private var tasks = emptyList<ManaLifeTask>()
        override fun readAll(): List<ManaLifeTask> = tasks.toList()
        override fun writeAll(tasks: List<ManaLifeTask>) { this.tasks = tasks.toList() }
    }

    @Test
    fun completesOnlyTheExplicitlyIdentifiedTask() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val task = manager.add("Подготовить MANA релиз", requiresConfirmation = true)
        val unrelated = manager.add("Не трогать эту задачу")
        val tool = ManaLifeTaskCompleteHydraTool(manager)

        val result = tool.execute("""{"taskId":"${task.id}"}""")

        assertEquals("Задача завершена: Подготовить MANA релиз", result)
        assertEquals(true, manager.list(includeCompleted = true).first { it.id == task.id }.completed)
        assertFalse(manager.list(includeCompleted = true).first { it.id == unrelated.id }.completed)
    }

    @Test
    fun rejectsMissingMalformedUnknownAndAlreadyCompletedTasks() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val tool = ManaLifeTaskCompleteHydraTool(manager)
        assertThrows(IllegalArgumentException::class.java) { tool.execute(" ") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("{invalid-json") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":4}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":"missing"}""") }
        val task = manager.add("Однократная задача")
        manager.complete(task.id, approvedByUser = true)
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("""{"taskId":"${task.id}"}""")
        }
    }

    @Test
    fun rejectsOversizedInputAndIsNotParallelSafe() {
        val tool = ManaLifeTaskCompleteHydraTool(ManaLifeManagerService())
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute(" ".repeat(ManaLifeTaskCompleteHydraTool.MAX_INPUT_CHARS + 1))
        }
        assertEquals("life.tasks.complete", tool.id)
        assertEquals("life.tasks.write", tool.capability.resource)
        assertEquals(SecurityAction.WRITE, tool.capability.action)
        assertFalse(tool.parallelSafe)
    }
}
