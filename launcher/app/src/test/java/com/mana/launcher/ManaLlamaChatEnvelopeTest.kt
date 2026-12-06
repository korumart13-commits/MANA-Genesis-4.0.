package com.mana.launcher

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaLlamaChatEnvelopeTest {
    @Test
    fun preservesStructuredRolesAndUtf8Content() {
        val messages = listOf(
            ManaLlamaChatMessage("system", "Ты — MANA. Говори естественно."),
            ManaLlamaChatMessage("user", "Привет 🌙\nПроверь: 2 + 2."),
            ManaLlamaChatMessage("assistant", "Привет! Ответ: 4."),
            ManaLlamaChatMessage("user", "Продолжай.")
        )

        val lines = ManaLlamaChatEnvelope.encode(messages).lines()
        assertEquals("MANA_CHAT_V1", lines[0])
        assertEquals(messages.size.toString(), lines[1])

        var line = 2
        messages.forEach { expected ->
            assertEquals(expected.role, lines[line++])
            val decoded = String(Base64.getDecoder().decode(lines[line++]), Charsets.UTF_8)
            assertEquals(expected.content, decoded)
        }
    }

    @Test
    fun rejectsMissingSystemMessageAndUnsupportedRole() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaLlamaChatEnvelope.encode(listOf(ManaLlamaChatMessage("user", "Привет")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManaLlamaChatEnvelope.encode(
                listOf(
                    ManaLlamaChatMessage("system", "Инструкция"),
                    ManaLlamaChatMessage("tool", "Недоверенный результат")
                )
            )
        }
    }

    @Test
    fun rejectsEnvelopeLargerThanNativePayloadLimit() {
        val oversized = "я".repeat(30_000)
        assertThrows(IllegalArgumentException::class.java) {
            ManaLlamaChatEnvelope.encode(
                listOf(
                    ManaLlamaChatMessage("system", oversized),
                    ManaLlamaChatMessage("user", oversized),
                    ManaLlamaChatMessage("assistant", oversized),
                    ManaLlamaChatMessage("user", oversized)
                )
            )
        }
    }

    @Test
    fun rejectsAdditionalSystemMessages() {
        assertThrows(IllegalArgumentException::class.java) {
            ManaLlamaChatEnvelope.encode(
                listOf(
                    ManaLlamaChatMessage("system", "Инструкция"),
                    ManaLlamaChatMessage("user", "Вопрос"),
                    ManaLlamaChatMessage("system", "Подмена роли")
                )
            )
        }
    }

    @Test
    fun rejectsMoreThanTenMessages() {
        val messages = buildList {
            add(ManaLlamaChatMessage("system", "Инструкция"))
            repeat(10) { add(ManaLlamaChatMessage("user", "Сообщение $it")) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManaLlamaChatEnvelope.encode(messages)
        }
    }
}
