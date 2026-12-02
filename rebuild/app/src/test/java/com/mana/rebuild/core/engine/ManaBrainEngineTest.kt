package com.mana.rebuild.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ManaBrainEngineTest {
    @Test fun requiresModelBeforeInferenceAndSupportsUnload() {
        val engine = ManaBrainEngine()
        assertFalse(engine.isReady)
        assertThrows(IllegalStateException::class.java) {
            engine.generateText("hello", maxNewTokens = 1)
        }

        assertTrue(engine.load(validCheckpoint().inputStream()) is ManaBrainEngine.LoadResult.Loaded)
        assertTrue(engine.isReady)
        assertEquals(260, engine.config?.vocabularySize)
        assertEquals(128, engine.config?.contextLength)
        engine.unload()
        assertFalse(engine.isReady)
        assertNull(engine.config)
    }

    @Test fun rejectedCheckpointDoesNotReplaceActiveModel() {
        val engine = ManaBrainEngine()
        assertTrue(engine.load(validCheckpoint().inputStream()) is ManaBrainEngine.LoadResult.Loaded)
        val before = engine.config

        val broken = validCheckpoint().also { it[0] = 0 }
        val result = engine.load(ByteArrayInputStream(broken))
        assertTrue(result is ManaBrainEngine.LoadResult.Rejected)
        assertTrue(engine.isReady)
        assertEquals(before, engine.config)
        engine.generateText("MANA", maxNewTokens = 1, topK = 1)
    }

    private fun validCheckpoint(): ByteArray {
        val shapes = ManaModelCheckpoint.expectedTensorShapes()
        val parameterCount = shapes.values.sumOf { shape ->
            shape.fold(1L) { acc, dim -> acc * dim.toLong() }
        }.toInt()
        val output = ByteArrayOutputStream()
        output.write("MANAMDL1".toByteArray(Charsets.US_ASCII))
        val header = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN)
        listOf(1, 260, 128, 32, 4, 2, 64, 29, parameterCount, 1, 17)
            .forEach { header.putInt(it) }
        header.putFloat(5f)
        header.putFloat(5f)
        output.write(header.array())

        val data = DataOutputStream(output)
        shapes.forEach { (name, shape) ->
            val encoded = name.toByteArray(Charsets.UTF_8)
            data.writeShort(java.lang.Short.reverseBytes(encoded.size.toShort()).toInt())
            data.write(encoded)
            data.writeByte(shape.size)
            shape.forEach { data.writeInt(Integer.reverseBytes(it)) }
            repeat(shape.fold(1) { acc, dim -> acc * dim }) {
                data.writeInt(Integer.reverseBytes(java.lang.Float.floatToIntBits(0f)))
            }
        }
        return output.toByteArray()
    }
}
