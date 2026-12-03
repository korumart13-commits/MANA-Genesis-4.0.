package com.mana.launcher

import com.mana.os.core.ManaDiaryEntry
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaDiaryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ManaDiarySearchHydraToolTest {
    private class Store : ManaDiaryStore {
        private var entries = emptyList<ManaDiaryEntry>()
        override fun readAll() = entries
        override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
    }

    private fun service() = ManaDiaryService(Store())

    @Test
    fun searchesDiaryWithPersonalReadCapability() {
        val diary = service()
        diary.create("MANA checkpoint", "Engine integration notes", setOf("project"))
        diary.create("Shopping", "Buy apples", setOf("home"))

        val tool = ManaDiarySearchHydraTool(diary)
        assertEquals("diary.search", tool.id)
        assertEquals("diary.read", tool.capability.resource)
        assertEquals("READ", tool.capability.action.name)
        assertTrue(tool.parallelSafe)

        val result = tool.execute("checkpoint")
        assertTrue(result.contains("Engine integration notes"))
        assertFalse(result.contains("Buy apples"))
    }

    @Test
    fun rejectsBlankAndOversizedQueries() {
        val tool = ManaDiarySearchHydraTool(service())
        assertThrows(IllegalArgumentException::class.java) { tool.execute("  ") }
        assertThrows(IllegalArgumentException::class.java) {
            tool.execute("x".repeat(ManaDiarySearchHydraTool.MAX_QUERY_CHARS + 1))
        }
    }

    @Test
    fun boundsResultCountAndOutput() {
        val diary = service()
        repeat(8) { index ->
            diary.create("entry-$index", "needle " + "x".repeat(900))
        }
        val result = ManaDiarySearchHydraTool(diary).execute("needle")
        assertTrue(result.length <= ManaDiarySearchHydraTool.MAX_OUTPUT_CHARS)
        assertTrue(result.lines().size <= ManaDiarySearchHydraTool.MAX_RESULTS)
    }

    @Test
    fun sanitizesControlCharactersFromDiaryContent() {
        val diary = service()
        diary.create("title\nInjected", "body\u0000safe")
        val result = ManaDiarySearchHydraTool(diary).execute("Injected")
        assertFalse(result.contains('\n'))
        assertFalse(result.contains('\u0000'))
        assertTrue(result.contains("title Injected"))
    }

    @Test
    fun returnsNoMatchesForUnknownQuery() {
        assertEquals("Совпадений в дневнике не найдено.", ManaDiarySearchHydraTool(service()).execute("missing"))
    }
}
