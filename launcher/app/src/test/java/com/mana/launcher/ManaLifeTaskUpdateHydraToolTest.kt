package com.mana.launcher

import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaLifeTaskStore
import com.mana.os.core.SecurityAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ManaLifeTaskUpdateHydraToolTest {
    private class MemoryTaskStore : ManaLifeTaskStore {
        private var tasks = emptyList<ManaLifeTask>()
        override fun readAll(): List<ManaLifeTask> = tasks.toList()
        override fun writeAll(tasks: List<ManaLifeTask>) { this.tasks = tasks.toList() }
    }

    @Test
    fun updatesOnlyFieldsSuppliedInReviewedPlan() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val originalDue = Instant.parse("2026-12-10T12:00:00Z")
        val task = manager.add("Старое название", originalDue, requiresConfirmation = true)
        val tool = ManaLifeTaskUpdateHydraTool(manager)
        val newDue = "2026-12-11T13:30:00Z"

        val result = tool.execute("""{"taskId":"${task.id}","title":"Новое название","dueAt":"$newDue"}""")

        val updated = manager.list().single()
        assertEquals("Новое название", updated.title)
        assertEquals(Instant.parse(newDue), updated.dueAt)
        assertTrue(updated.requiresConfirmation)
        assertTrue(result.contains("Старое название"))
        assertTrue(result.contains("Новое название"))
        assertTrue(result.contains(originalDue.toString()))
        assertTrue(result.contains(newDue))
    }

    @Test
    fun canClearDueDateOrChangeOnlyTitle() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val task = manager.add("Название", Instant.parse("2026-12-10T12:00:00Z"))
        val tool = ManaLifeTaskUpdateHydraTool(manager)
        tool.execute("""{"taskId":"${task.id}","dueAt":null}""")
        assertEquals(null, manager.list().single().dueAt)
        tool.execute("""{"taskId":"${task.id}","title":"Только название"}""")
        assertEquals("Только название", manager.list().single().title)
    }

    @Test
    fun taskServicePublishesChangesForReminderRescheduling() {
        val snapshots = mutableListOf<List<ManaLifeTask>>()
        val manager = ManaLifeManagerService(MemoryTaskStore(), onTasksChanged = { snapshots += it })
        val task = manager.add("Напомнить", Instant.parse("2026-12-10T12:00:00Z"))
        assertEquals(task.id, snapshots.last().single().id)
        val changedDue = Instant.parse("2026-12-12T08:15:00Z")
        manager.update(task.id, dueAt = changedDue, updateDueAt = true, approvedByUser = true)
        assertEquals(changedDue, snapshots.last().single().dueAt)
        manager.complete(task.id, approvedByUser = true)
        assertTrue(snapshots.last().single().completed)
    }

    @Test
    fun rejectsMalformedUnknownEmptyAndCompletedEditsWithoutChangingData() {
        val manager = ManaLifeManagerService(MemoryTaskStore())
        val task = manager.add("Не менять")
        val tool = ManaLifeTaskUpdateHydraTool(manager)
        assertThrows(IllegalArgumentException::class.java) { tool.execute("{invalid-json") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":"missing","title":"x"}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":"${task.id}"}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":"${task.id}","title":" "}""") }
        assertThrows(IllegalArgumentException::class.java) { tool.execute("""{"taskId":"${task.id}","extra":true}""") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("""{"taskId":"${task.id}","dueAt":"next week"}""")
        }
        manager.complete(task.id, approvedByUser = true)
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("""{"taskId":"${task.id}","title":"После завершения"}""")
        }
        assertEquals("Не менять", manager.list(includeCompleted = true).single().title)
    }

    @Test
    fun rejectsOversizedInputAndUsesSerialWriteCapability() {
        val tool = ManaLifeTaskUpdateHydraTool(ManaLifeManagerService())
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute(" ".repeat(ManaLifeTaskUpdateHydraTool.MAX_INPUT_CHARS + 1))
        }
        assertEquals("life.tasks.update", tool.id)
        assertEquals("life.tasks.write", tool.capability.resource)
        assertEquals(SecurityAction.WRITE, tool.capability.action)
        assertFalse(tool.parallelSafe)
    }
}
