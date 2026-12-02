package com.mana.rebuild.core.engine

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs

class ManaModelV2PythonParityTest {
    @Test fun pythonTokenizerAndCheckpointMatchKotlinRuntimeWhenFixturesAvailable() {
        val checkpointPath = System.getenv("MANA_V2_CHECKPOINT_PATH")
        val tokenizerPath = System.getenv("MANA_V2_TOKENIZER_PATH")
        val referencePath = System.getenv("MANA_V2_REFERENCE_LOGITS_PATH")
        assumeTrue(
            !checkpointPath.isNullOrBlank() &&
                !tokenizerPath.isNullOrBlank() &&
                !referencePath.isNullOrBlank()
        )
        val reference = JSONObject(File(referencePath!!).readText(Charsets.UTF_8))
        assertEquals("MANA-V2-PYTHON-LOGITS-1", reference.getString("format"))
        val tokenizerHash = reference.getString("tokenizer_sha256")
        val tokenizer = FileInputStream(File(tokenizerPath!!)).use {
            ManaBPETokenizer.read(it)
        }
        assertEquals(tokenizerHash, tokenizer.sha256)
        val tokenizerText = reference.getString("tokenizer_text")
        val expectedTokenArray = reference.getJSONArray("tokenizer_token_ids")
        val expectedTokenIds = IntArray(expectedTokenArray.length()) {
            expectedTokenArray.getInt(it)
        }
        val actualTokenIds = tokenizer.encode(tokenizerText, addBos = true, addEos = true)
        assertArrayEquals(expectedTokenIds, actualTokenIds)
        assertEquals(tokenizerText, tokenizer.decode(actualTokenIds))

        val tokenArray = reference.getJSONArray("token_ids")
        val tokens = IntArray(tokenArray.length()) { tokenArray.getInt(it) }
        val expectedArray = reference.getJSONArray("logits")
        val expected = FloatArray(expectedArray.length()) { expectedArray.getDouble(it).toFloat() }
        val checkpoint = FileInputStream(File(checkpointPath!!)).use {
            ManaModelV2Checkpoint.read(it, tokenizer.sha256)
        }
        val actual = ManaModelV2(checkpoint).nextTokenLogits(tokens)
        assertEquals(expected.size, actual.size)
        var maximumError = 0f
        for (index in expected.indices) {
            maximumError = maxOf(maximumError, abs(expected[index] - actual[index]))
        }
        assertTrue("Python/Kotlin logits max error was $maximumError", maximumError < 1e-3f)
    }
}
