package com.mana.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaGemma3ChatTemplateTest {
    @Test
    fun formatsSystemAndOwnerRequestUsingGemma3Turns() {
        val formatted = ManaGemma3ChatTemplate.format(
            "Персона MANA\n\nЗапрос владельца:\nПроверь локальный движок."
        )
        assertTrue(formatted.startsWith("<bos><start_of_turn>system\nПерсона MANA<end_of_turn>"))
        assertTrue(formatted.contains("<start_of_turn>user\nПроверь локальный движок.<end_of_turn>"))
        assertTrue(formatted.endsWith("<start_of_turn>model\n"))
    }

    @Test
    fun usesManaPersonaWhenNoExplicitSystemSectionExists() {
        val formatted = ManaGemma3ChatTemplate.format("Привет, Мана!")
        assertTrue(formatted.contains(ManaPersona.SYSTEM_PROMPT.trim()))
        assertTrue(formatted.contains("<start_of_turn>user\nПривет, Мана!<end_of_turn>"))
        assertFalse(formatted.contains("Запрос владельца:\nПривет"))
    }
}
