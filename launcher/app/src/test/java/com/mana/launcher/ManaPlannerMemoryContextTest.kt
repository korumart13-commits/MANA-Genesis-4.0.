package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaMemoryItem
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaPlannerMemoryContextTest {
    private fun item(id: String, sensitivity: DataSensitivity, content: String) = ManaMemoryItem(
        id = id,
        category = "category-$id",
        content = content,
        sensitivity = sensitivity,
        createdAt = Instant.parse("2026-12-03T00:00:00Z")
    )

    @Test
    fun onlyPublicAndPersonalEntriesAreIncluded() {
        val context = ManaPlannerMemoryContext.from(
            listOf(
                item("public", DataSensitivity.PUBLIC, "public note"),
                item("personal", DataSensitivity.PERSONAL, "personal note"),
                item("sensitive", DataSensitivity.SENSITIVE, "sensitive note"),
                item("secret", DataSensitivity.SECRET, "secret note")
            )
        )

        assertNotNull(context)
        assertTrue(context!!.contains("public note"))
        assertTrue(context.contains("personal note"))
        assertFalse(context.contains("sensitive note"))
        assertFalse(context.contains("secret note"))
    }

    @Test
    fun contextIsBoundedToFourEntriesAndContentLength() {
        val context = ManaPlannerMemoryContext.from(
            (1..8).map { item("item-$it", DataSensitivity.PERSONAL, "x".repeat(2_000)) }
        )

        assertNotNull(context)
        assertTrue(context!!.length <= 6_000)
        assertEquals(4, context.lines().size)
        assertTrue(context.lines().all { it.length <= 1_400 })
    }

    @Test
    fun noMatchingMemoryReturnsNull() {
        assertNull(ManaPlannerMemoryContext.from(emptyList()))
        assertNull(ManaPlannerMemoryContext.from(listOf(item("secret", DataSensitivity.SECRET, "private"))))
    }
}
