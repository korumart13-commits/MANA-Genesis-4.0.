package com.mana.rebuild.core.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ManaMicroModelTest {
    private fun zeroCheckpoint(): ManaModelCheckpoint {
        val shapes = ManaModelCheckpoint.expectedTensorShapes()
        val parameterCount = shapes.values.sumOf { shape -> shape.fold(1L) { acc, dim -> acc * dim.toLong() } }.toInt()
        val out = ByteArrayOutputStream()
        out.write("MANAMDL1".toByteArray(Charsets.US_ASCII))
        val header = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN)
        listOf(1, 260, 128, 32, 4, 2, 64, 29, parameterCount, 1, 7).forEach { header.putInt(it) }
        header.putFloat(5f)
        header.putFloat(5f)
        out.write(header.array())
        val data = DataOutputStream(out)
        for ((name, shape) in shapes) {
            val encoded = name.toByteArray(Charsets.UTF_8)
            data.writeShort(java.lang.Short.reverseBytes(encoded.size.toShort()).toInt())
            data.write(encoded)
            data.writeByte(shape.size)
            shape.forEach { data.writeInt(Integer.reverseBytes(it)) }
            repeat(shape.fold(1) { a, b -> a * b }) {
                data.writeInt(Integer.reverseBytes(java.lang.Float.floatToIntBits(0f)))
            }
        }
        return ManaModelCheckpoint.read(ByteArrayInputStream(out.toByteArray()))
    }

    @Test fun zeroWeightsProduceFiniteZeroLogits() {
        val model = ManaMicroModel(zeroCheckpoint())
        val logits = model.logits(intArrayOf(ManaTokenizer.BOS, ManaTokenizer.BYTE_TOKEN_OFFSET + 65))
        assertEquals(260, logits.size)
        assertTrue(logits.all { it == 0f && it.isFinite() })
    }

    @Test fun generationIsRepeatableForTheSameSeed() {
        val model = ManaMicroModel(zeroCheckpoint())
        val prompt = intArrayOf(ManaTokenizer.BOS, ManaTokenizer.BYTE_TOKEN_OFFSET + 65)
        assertArrayEquals(
            model.generate(prompt, 8, temperature = 1f, topK = 5, seed = 42),
            model.generate(prompt, 8, temperature = 1f, topK = 5, seed = 42)
        )
    }

    @Test fun rejectsInvalidPromptAndGenerationParameters() {
        val model = ManaMicroModel(zeroCheckpoint())
        assertThrows(IllegalArgumentException::class.java) { model.logits(intArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) {
            model.generate(intArrayOf(ManaTokenizer.BOS), -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            model.generate(intArrayOf(ManaTokenizer.BOS), 1, temperature = 0f)
        }
    }
}
