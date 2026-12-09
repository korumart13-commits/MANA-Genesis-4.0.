package com.mana.rebuild.core.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaTokenizerTest {
    private val tokenizer = ManaTokenizer()

    @Test fun roundTripsRussianEnglishAndEmoji() {
        val text = "Привет, MANA! 🌌"
        assertEquals(text, tokenizer.decode(tokenizer.encode(text)))
    }

    @Test fun addsAndIgnoresBoundaryTokens() {
        val encoded = tokenizer.encode("MANA", addBos = true, addEos = true)
        assertEquals(ManaTokenizer.BOS, encoded.first())
        assertEquals(ManaTokenizer.EOS, encoded.last())
        assertEquals("MANA", tokenizer.decode(encoded))
    }

    @Test fun byteVocabularyIsStableAndBounded() {
        assertEquals(260, tokenizer.vocabularySize)
        assertArrayEquals(
            intArrayOf(
                ManaTokenizer.BYTE_TOKEN_OFFSET,
                ManaTokenizer.BYTE_TOKEN_OFFSET + 0xC3,
                ManaTokenizer.BYTE_TOKEN_OFFSET + 0xBF
            ),
            tokenizer.encode("\u0000\u00ff")
        )
    }

    @Test fun rejectsOversizedInputAndUnknownTokenIds() {
        assertThrows(IllegalArgumentException::class.java) {
            tokenizer.encode("too long", maxTokens = 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            tokenizer.decode(intArrayOf(999))
        }
    }

    @Test fun handlesEmptyText() {
        assertEquals(0, tokenizer.encode("").size)
        assertEquals("", tokenizer.decode(intArrayOf()))
    }
}
