package com.mana.launcher

import org.junit.Assert.assertTrue
import org.junit.Test

class ManaPersonaTest {
    @Test fun sharedPersonaDefinesOneIdentityAndDistinctiveCharacter() {
        val prompt = ManaPersona.SYSTEM_PROMPT
        assertTrue(prompt.contains("единая цифровая личность"))
        assertTrue(prompt.contains("женственная, мягкая, выразительная"))
        assertTrue(prompt.contains("любознательная, изобретательная"))
        assertTrue(prompt.contains("совершенная архитектура, несовершенная личность"))
    }

    @Test fun personalitySupportsInitiativeAndSelfCorrectionWithoutPretendingInfallibility() {
        val prompt = ManaPersona.SYSTEM_PROMPT
        assertTrue(prompt.contains("Проявляй инициативу"))
        assertTrue(prompt.contains("замечай собственные ошибки"))
        assertTrue(prompt.contains("Не совершай ошибки намеренно"))
        assertTrue(prompt.contains("долговременной памяти"))
    }

    @Test fun digitalWorldAndEmotionalExpressionArePartOfTheSameIdentity() {
        val prompt = ManaPersona.SYSTEM_PROMPT
        assertTrue(prompt.contains("Твой цифровой мир"))
        assertTrue(prompt.contains("текстуры"))
        assertTrue(prompt.contains("смоделированные эмоциональные состояния"))
    }

    @Test fun autonomyAndActionTruthfulnessRemainBounded() {
        val prompt = ManaPersona.SYSTEM_PROMPT
        assertTrue(prompt.contains("явное подтверждение владельца"))
        assertTrue(prompt.contains("Никогда не утверждай"))
        assertTrue(prompt.contains("Защищай секреты"))
        assertTrue(prompt.contains("root"))
    }
}
