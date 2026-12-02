package com.mana.rebuild.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaContextBuilderTest {
    private fun hit(id: String, text: String, score: Int = 2) =
        ManaMemoryRepository.SearchHit(
            ManaMemoryRecord(id, ManaMemoryRecord.Kind.PREFERENCE, text, "user", 1L, 1f),
            score
        )

    @Test fun keepsCurrentQueryAndAddsRelevantMemoryWithinByteTokenBudget() {
        val result = ManaMemoryRepository.SearchResult.Success(
            listOf(hit("m1", "Предпочитает синий цвет"))
        )
        val context = ManaContextBuilder().build("Какой мой любимый цвет?", result)
        assertTrue(context.prompt.contains("Запрос:"))
        assertTrue(context.prompt.contains("Предпочитает синий цвет"))
        assertEquals(listOf("m1"), context.includedMemoryIds)
        assertTrue(context.usedUtf8Bytes <= 126)
    }

    @Test fun alwaysKeepsQueryWhenMemoryDoesNotFit() {
        val result = ManaMemoryRepository.SearchResult.Success(
            listOf(hit("m1", "Очень длинная запись ".repeat(30)))
        )
        val context = ManaContextBuilder().build("Короткий вопрос", result)
        assertTrue(context.prompt.contains("Короткий вопрос"))
        assertTrue(context.includedMemoryIds.isEmpty())
        assertTrue(context.usedUtf8Bytes <= 126)
    }

    @Test fun truncatesLongUnicodeQueryWithoutBreakingUtf8() {
        val context = ManaContextBuilder().build("я".repeat(300), ManaMemoryRepository.SearchResult.Success(emptyList()))
        assertTrue(context.usedUtf8Bytes <= 126)
        assertTrue(context.prompt.toByteArray(Charsets.UTF_8).size <= 126)
        assertTrue(context.prompt.startsWith("Запрос: я"))
    }

    @Test fun supportsLargerV2ByteBudgetWithoutExceedingIt() {
        val context = ManaContextBuilder().build(
            "x".repeat(3000),
            ManaMemoryRepository.SearchResult.Success(emptyList()),
            maxPromptTokens = 2047
        )
        assertTrue(context.prompt.startsWith("Запрос: "))
        assertTrue(context.usedUtf8Bytes <= 2046)
        assertTrue(context.prompt.toByteArray(Charsets.UTF_8).size <= 2046)
    }

    @Test fun rejectsPromptBudgetAboveSafetyLimit() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ManaContextBuilder().build(
                "query",
                ManaMemoryRepository.SearchResult.Success(emptyList()),
                maxPromptTokens = 32769
            )
        }
    }

    @Test fun ignoresMemorySearchFailureAndKeepsQuery() {
        val result = ManaMemoryRepository.SearchResult.Failure("keystore unavailable")
        val context = ManaContextBuilder().build("Что дальше?", result)
        assertEquals("Запрос: Что дальше?", context.prompt)
        assertTrue(context.includedMemoryIds.isEmpty())
    }
}
