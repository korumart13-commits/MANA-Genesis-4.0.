package com.mana.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaQwen3ChatTemplateTest {
    @Test
    fun formatsManaPersonaAndOwnerRequestAsQwenChatMessages() {
        val formatted = ManaQwen3ChatTemplate.format(
            "Персона MANA\n\nЗапрос владельца:\nСколько будет 2 + 2?"
        )

        assertTrue(formatted.startsWith("<|im_start|>system\nПерсона MANA<|im_end|>"))
        assertTrue(formatted.contains("<|im_start|>user\nСколько будет 2 + 2?\n/no_think<|im_end|>"))
        assertTrue(formatted.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun usesManaPersonaWhenPromptHasNoExplicitSystemSection() {
        val formatted = ManaQwen3ChatTemplate.format("Привет, MANA!")

        assertTrue(formatted.contains(ManaPersona.SYSTEM_PROMPT.trim()))
        assertTrue(formatted.contains("<|im_start|>user\nПривет, MANA!\n/no_think"))
        assertFalse(formatted.contains("Запрос владельца:\nПривет"))
    }
}
