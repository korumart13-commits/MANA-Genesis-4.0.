package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaMemoryItem
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaMemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ManaMemorySearchHydraToolTest {
    private class Store : ManaMemoryStore {
        private var items = emptyList<ManaMemoryItem>()
        override fun readAll() = items
        override fun writeAll(items: List<ManaMemoryItem>) { this.items = items.toList() }
    }

    private fun service(): ManaMemoryService = ManaMemoryService(Store())

    @Test
    fun returnsOnlyMatchingLocalMemoryAndDeclaresPersonalReadCapability() {
        val memory = service()
        memory.remember("project", "MANA engine checkpoint", DataSensitivity.PERSONAL)
        memory.remember("food", "favorite soup", DataSensitivity.PERSONAL)
        memory.remember("secret", "private credential", DataSensitivity.SECRET)

        val tool = ManaMemorySearchHydraTool(memory)
        assertEquals("memory.search", tool.id)
        assertEquals("memory.read", tool.capability.resource)
        assertEquals("READ", tool.capability.action.name)
        assertTrue(tool.parallelSafe)

        val result = tool.execute("checkpoint")
        assertTrue(result.contains("MANA engine checkpoint"))
        assertFalse(result.contains("favorite soup"))
        assertFalse(result.contains("private credential"))
    }

    @Test
    fun rejectsBlankAndOversizedQueries() {
        val tool = ManaMemorySearchHydraTool(service())
        assertThrows(IllegalArgumentException::class.java) { tool.execute("  ") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("x".repeat(ManaMemorySearchHydraTool.MAX_QUERY_CHARS + 1))
        }
    }

    @Test
    fun limitsResultCountAndOutputSize() {
        val memory = service()
        repeat(8) { index ->
            memory.remember("category-$index", "needle " + "x".repeat(900), DataSensitivity.PERSONAL)
        }
        val result = ManaMemorySearchHydraTool(memory).execute("needle")
        assertTrue(result.length <= ManaMemorySearchHydraTool.MAX_OUTPUT_CHARS)
        assertTrue(result.isNotBlank())
        assertTrue(result.lines().size <= ManaMemorySearchHydraTool.MAX_RESULTS)
    }

    @Test
    fun doesNotReturnExpiredMemory() {
        val store = Store()
        val memory = ManaMemoryService(store)
        memory.remember(
            "old",
            "needle expired",
            DataSensitivity.PERSONAL,
            expiresAt = Instant.parse("2026-12-01T00:00:00Z"),
            now = Instant.parse("2026-11-30T00:00:00Z")
        )
        assertEquals("Совпадений в локальной памяти не найдено.", ManaMemorySearchHydraTool(memory).execute("needle"))
    }
}
