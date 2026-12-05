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

    @Test fun leavesUnknownWordsUnchanged() {
        assertNull(ManaTextCorrection.correct("Mana", false))
        assertNull(ManaTextCorrection.correct("keyboard", true))
    }

    @Test fun doesNotCorrectBlankInput() {
        assertNull(ManaTextCorrection.correct(" ", true))
    }
}
