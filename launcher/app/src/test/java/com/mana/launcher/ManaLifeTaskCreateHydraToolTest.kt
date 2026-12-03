package com.mana.launcher

import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaLifeTaskStore
import com.mana.os.core.SecurityAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

class ManaLifeTaskCreateHydraToolTest {
    private class MemoryTaskStore : ManaLifeTaskStore {
        private var tasks = emptyList<ManaLifeTask>()
        override fun readAll(): List<ManaLifeTask> = tasks.toList()
        override fun writeAll(tasks: List<ManaLifeTask>) { this.tasks = tasks.toList() }
    }

    @Test
    fun createsOneTaskAndMarksItForConfirmation() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val tool = ManaLifeTaskCreateHydraTool(manager)

        val result = tool.execute("""{"title":"Подготовить MANA релиз"}""")

        val created = manager.list().single()
        assertTrue(result.contains(created.id))
        assertEquals("Подготовить MANA релиз", created.title)
        assertTrue(created.requiresConfirmation)
        assertEquals(false, created.completed)
    }

    @Test
    fun acceptsOnlyBoundedTitleAndOptionalIsoInstant() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val tool = ManaLifeTaskCreateHydraTool(manager)
        val due = "2026-12-10T12:00:00Z"
        tool.execute("""{"title":"Проверить сборку","dueAt":"$due"}""")
        assertEquals(Instant.parse(due), manager.list().single().dueAt)
    }

    @Test
    fun rejectsMalformedUnknownAndInvalidFields() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val tool = ManaLifeTaskCreateHydraTool(manager)
        assertThrows(IllegalArgumentException::class.java) { tool.execute("{invalid-json") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"title":" "}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"title":4}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"title":"x","extra":true}""") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("""{"title":"x","dueAt":"tomorrow"}""")
        }
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun rejectsOversizedInputAndIsSerialOnlyWithWriteCapability() {
        val tool = ManaLifeTaskCreateHydraTool(ManaLifeManagerService())
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute(" ".repeat(ManaLifeTaskCreateHydraTool.MAX_INPUT_CHARS + 1))
        }
        assertEquals("life.tasks.create", tool.id)
        assertEquals("life.tasks.write", tool.capability.resource)
        assertEquals(SecurityAction.WRITE, tool.capability.action)
        assertEquals(false, tool.parallelSafe)
    }
}
