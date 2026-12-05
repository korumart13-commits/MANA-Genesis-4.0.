package com.mana.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaLanguageStateTest {
    @Test fun cyclesRussianEnglishJapaneseAndBackToRussian() {
        val state = ManaLanguageState("ru")

        assertEquals("RU", state.label)
        assertEquals("ru-RU", state.speechLanguageTag)
        assertEquals("en", state.cycle())
        assertEquals("EN", state.label)
        assertTrue(state.english)
        assertFalse(state.japanese)
        assertEquals("en-US", state.speechLanguageTag)
        assertEquals("ja", state.cycle())
        assertEquals("日本", state.label)
        assertTrue(state.japanese)
        assertFalse(state.english)
        assertEquals("ja-JP", state.speechLanguageTag)
        assertEquals("ru", state.cycle())
        assertEquals("RU", state.label)
        assertFalse(state.english)
        assertFalse(state.japanese)
    }

    @Test fun swipingRightMovesBackAndWrapsToJapanese() {
        val state = ManaLanguageState("en")
        assertEquals("ru", state.cycle(-1))
        assertEquals("ja", state.cycle(-1))
        assertEquals("日本", state.label)
    }

    @Test fun swipingLeftAdvancesFromJapaneseToRussian() {
        val state = ManaLanguageState("ja")
        assertEquals("ru", state.cycle(1))
        assertEquals("en", state.cycle(1))
    }

    @Test fun restoresEachSupportedLanguage() {
        assertEquals("EN", ManaLanguageState("en").label)
        assertEquals("日本", ManaLanguageState("ja").label)
        assertEquals("RU", ManaLanguageState("ru").label)
    }

    @Test fun unknownSavedLanguageFallsBackToRussian() {
        val state = ManaLanguageState("unsupported")
        assertEquals("RU", state.label)
        assertEquals("ru-RU", state.speechLanguageTag)
        assertEquals("en", state.cycle())
    }
}
