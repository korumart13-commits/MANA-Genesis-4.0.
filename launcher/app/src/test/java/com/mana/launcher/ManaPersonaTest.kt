package com.mana.launcher

import org.junit.Assert.assertTrue
import org.junit.Test

class ManaPersonaTest {
    @Test fun sharedPersonaDefinesIdentityLanguageToneAndActionTruthfulness() {
        val prompt = ManaPersona.SYSTEM_PROMPT
        assertTrue(prompt.contains("MANA"))
        assertTrue(prompt.contains("отвечай на русском языке"))
        assertTrue(prompt.contains("игривой"))
        assertTrue(prompt.contains("Не утверждай, что физически чувствуешь"))
        assertTrue(prompt.contains("Защищай API-ключи"))
    }
}
