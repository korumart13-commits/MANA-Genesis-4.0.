package com.mana.rebuild.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Cross-runtime test: consume a checkpoint exported by the Python Model Lab smoke run. */
class ManaPythonCheckpointInteropTest {
    @Test
    fun pythonExportedCheckpointLoadsAndRunsInKotlinRuntime() {
        val checkpointPath = System.getenv("MANA_CHECKPOINT_PATH")
        assumeTrue("Set MANA_CHECKPOINT_PATH in the cross-runtime smoke workflow", !checkpointPath.isNullOrBlank())

        val checkpoint = ManaModelCheckpoint.read(File(checkpointPath!!).inputStream())
        assertEquals(260, checkpoint.config.vocabularySize)
        assertEquals(128, checkpoint.config.contextLength)
        assertEquals(37_888, checkpoint.tensorNames().sumOf { checkpoint.tensor(it).size })

        val tokens = intArrayOf(ManaTokenizer.BOS, 4 + 65, 4 + 66, 4 + 67)
        val logits = ManaMicroModel(checkpoint).logits(tokens)
        assertEquals(260, logits.size)
        assertTrue("Kotlin runtime returned non-finite logits", logits.all { it.isFinite() })

        val referencePath = System.getenv("MANA_REFERENCE_LOGITS_PATH")
        assumeTrue("Set MANA_REFERENCE_LOGITS_PATH for numerical parity", !referencePath.isNullOrBlank())
        val reference = File(referencePath!!).readLines().filter { it.isNotBlank() }.map { it.toFloat() }
        assertEquals(260, reference.size)
        reference.forEachIndexed { index, expected ->
            assertEquals("Python/Kotlin logit[$index]", expected, logits[index], 0.001f)
        }
    }
}
