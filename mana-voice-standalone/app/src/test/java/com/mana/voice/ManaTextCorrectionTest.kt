package com.mana.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManaTextCorrectionTest {
    @Test fun correctsKnownRussianTypos() {
        assertEquals("привет", ManaTextCorrection.correct("превет", false))
        assertEquals("Спасибо", ManaTextCorrection.correct("Спосибо", false))
    }

    @Test fun correctsKnownEnglishTypos() {
        assertEquals("the", ManaTextCorrection.correct("teh", true))
        assertEquals("Because", ManaTextCorrection.correct("Becuase", true))
        assertEquals("THE", ManaTextCorrection.correct("TEH", true))
    }

    @Test fun correctsAdditionalCommonRussianAndEnglishTypos() {
        assertEquals("пожалуйста", ManaTextCorrection.correct("пожалуста", false))
        assertEquals("Короче", ManaTextCorrection.correct("Кароче", false))
        assertEquals("DEFINITELY", ManaTextCorrection.correct("DEFINATELY", true))
        assertEquals("don't", ManaTextCorrection.correct("dont", true))
    }

    @Test fun preservesInitialCapitalizationForNewEntries() {
        assertEquals("Извините", ManaTextCorrection.correct("Извените", false))
        assertEquals("Separate", ManaTextCorrection.correct("Seperate", true))
    }

    @Test fun correctsTrailingWordBeforeSpaceOrPunctuation() {
        assertEquals("don't", ManaTextCorrection.correctTrailingWord("please dont", true))
        assertEquals("Пожалуйста", ManaTextCorrection.correctTrailingWord("Скажи Пожалуста", false))
        assertNull(ManaTextCorrection.correctTrailingWord("please ", true))
        assertNull(ManaTextCorrection.correctTrailingWord("hello", true))
    }

    @Test fun leavesUnknownWordsUnchanged() {
        assertNull(ManaTextCorrection.correct("Mana", false))
        assertNull(ManaTextCorrection.correct("keyboard", true))
    }

    @Test fun doesNotCorrectBlankInput() {
        assertNull(ManaTextCorrection.correct(" ", true))
    }
}
