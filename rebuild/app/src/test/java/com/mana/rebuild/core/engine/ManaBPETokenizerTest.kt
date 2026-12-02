package com.mana.rebuild.core.engine

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class ManaBPETokenizerTest {
    private fun tokenizerBytes(): ByteArray {
        val root = JSONObject()
            .put("format", "MANA-BPE-TOKENIZER-1")
            .put("base_vocab_size", 260)
            .put("vocab_size", 261)
            .put("merges", org.json.JSONArray().put(org.json.JSONArray().put(108).put(108)))
        return (root.toString() + "\n").toByteArray(StandardCharsets.UTF_8)
    }

    @Test fun byteFallbackRoundTripsRussianEmojiAndUnseenText() {
        val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes()))
        val text = "Привет MANA! 🧠 日本語"
        assertEquals(text, tokenizer.decode(tokenizer.encode(text)))
    }

    @Test fun appliesMergeRulesInTrainingOrder() {
        val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes()))
        val encoded = tokenizer.encode("ll")
        assertArrayEquals(intArrayOf(260), encoded)
        assertEquals("ll", tokenizer.decode(encoded))
    }

    @Test fun specialTokensCanBeAddedAndSkippedOnDecode() {
        val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes()))
        val encoded = tokenizer.encode("MANA", addBos = true, addEos = true)
        assertEquals(ManaBPETokenizer.BOS, encoded.first())
        assertEquals(ManaBPETokenizer.EOS, encoded.last())
        assertEquals("MANA", tokenizer.decode(encoded))
    }

    @Test fun rejectsUnknownIdsAndMalformedUtf8() {
        val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes()))
        assertThrows(IllegalArgumentException::class.java) {
            tokenizer.decode(intArrayOf(999))
        }
        assertThrows(IllegalArgumentException::class.java) {
            tokenizer.decode(intArrayOf(ManaBPETokenizer.BYTE_OFFSET + 255))
        }
    }

    @Test fun exposesExactFileSha256() {
        val raw = tokenizerBytes()
        val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(raw))
        val expected = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") {
            "%02x".format(it)
        }
        assertEquals(expected, tokenizer.sha256)
    }
}
