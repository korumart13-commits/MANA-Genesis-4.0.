package com.mana.rebuild.core.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Golden-logit parity fixture generated with the independent PyTorch training graph.
 * Tolerance accounts for float32 accumulation-order differences between CPU kernels.
 */
class ManaMicroModelParityTest {
    @Test fun kotlinInferenceMatchesPyTorchReferenceLogits() {
        val checkpoint = deterministicCheckpoint()
        val logits = ManaMicroModel(checkpoint).logits(
            intArrayOf(ManaTokenizer.BOS, 4 + 65, 4 + 66, 4 + 67)
        )
        val indexes = intArrayOf(0, 1, 2, 3, 4, 5, 10, 42, 100, 259)
        val expected = floatArrayOf(
            -0.024501361f,
            0.026663743f,
            0.032398887f,
            -0.031641565f,
            -0.030848360f,
            0.009177011f,
            0.017199930f,
            0.011416512f,
            -0.047043644f,
            0.045431517f
        )
        indexes.forEachIndexed { index, token ->
            assertEquals("logit[$token]", expected[index], logits[token], 0.0002f)
        }
    }

    private fun deterministicCheckpoint(): ManaModelCheckpoint {
        val shapes = ManaModelCheckpoint.expectedTensorShapes()
        val parameterCount = shapes.values.sumOf { shape -> shape.fold(1L) { acc, dim -> acc * dim.toLong() } }.toInt()
        val out = ByteArrayOutputStream()
        out.write("MANAMDL1".toByteArray(Charsets.US_ASCII))
        val header = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN)
        listOf(1, 260, 128, 32, 4, 2, 64, 29, parameterCount, 1, 20261202)
            .forEach { header.putInt(it) }
        header.putFloat(1f)
        header.putFloat(1f)
        out.write(header.array())

        val data = DataOutputStream(out)
        shapes.entries.forEachIndexed { ordinal, (name, shape) ->
            val encoded = name.toByteArray(Charsets.UTF_8)
            data.writeShort(java.lang.Short.reverseBytes(encoded.size.toShort()).toInt())
            data.write(encoded)
            data.writeByte(shape.size)
            shape.forEach { data.writeInt(Integer.reverseBytes(it)) }
            val count = shape.fold(1) { a, b -> a * b }
            repeat(count) { index ->
                var value = ((((ordinal + 1) * 31 + index * 7) % 101) - 50) * 0.0001f
                if (name.endsWith(".weight") && shape.size == 1) value += 1f
                data.writeInt(Integer.reverseBytes(java.lang.Float.floatToIntBits(value)))
            }
        }
        return ManaModelCheckpoint.read(out.toByteArray().inputStream())
    }
}
