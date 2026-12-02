package com.mana.rebuild.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ManaModelCheckpointTest {
    private fun fixture(value: Float = 0.125f, trailing: Boolean = false): ByteArray {
        val shapes = ManaModelCheckpoint.expectedTensorShapes()
        val parameterCount = shapes.values.sumOf { shape -> shape.fold(1L) { acc, dim -> acc * dim.toLong() } }.toInt()
        val out = ByteArrayOutputStream()
        out.write("MANAMDL1".toByteArray(Charsets.US_ASCII))
        val header = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(1)
        header.putInt(260)
        header.putInt(128)
        header.putInt(32)
        header.putInt(4)
        header.putInt(2)
        header.putInt(64)
        header.putInt(29)
        header.putInt(parameterCount)
        header.putInt(100)
        header.putInt(20261202)
        header.putFloat(4.5f)
        header.putFloat(4.7f)
        out.write(header.array())
        val data = DataOutputStream(out)
        for ((name, shape) in shapes) {
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            data.writeShort(java.lang.Short.reverseBytes(nameBytes.size.toShort()).toInt())
            data.write(nameBytes)
            data.writeByte(shape.size)
            for (dimension in shape) {
                data.writeInt(Integer.reverseBytes(dimension))
            }
            val count = shape.fold(1) { a, b -> a * b }
            repeat(count) { index ->
                val current = if (name == "tok_emb.weight" && index == 0) value else 0f
                data.writeInt(Integer.reverseBytes(java.lang.Float.floatToIntBits(current)))
            }
        }
        if (trailing) data.writeByte(0x55)
        return out.toByteArray()
    }

    @Test fun readsKnownNativeCheckpointAndProtectsParameterCopies() {
        val checkpoint = ManaModelCheckpoint.read(ByteArrayInputStream(fixture()))
        assertEquals(29, checkpoint.tensorNames().size)
        assertEquals(100L, checkpoint.config.trainingSteps)
        assertEquals(20261202L, checkpoint.config.seed)
        val weights = checkpoint.tensor("tok_emb.weight")
        assertEquals(0.125f, weights[0], 0f)
        weights[0] = 9f
        assertEquals(0.125f, checkpoint.tensor("tok_emb.weight")[0], 0f)
    }

    @Test fun rejectsWrongMagicAndTrailingBytes() {
        val invalidMagic = fixture().also { it[0] = 0 }
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelCheckpoint.read(ByteArrayInputStream(invalidMagic))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelCheckpoint.read(ByteArrayInputStream(fixture(trailing = true)))
        }
    }

    @Test fun rejectsNonFiniteWeights() {
        val bytes = fixture(Float.NaN)
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelCheckpoint.read(ByteArrayInputStream(bytes))
        }
    }

    @Test fun rejectsTruncatedFiles() {
        val bytes = fixture().copyOf(100)
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelCheckpoint.read(ByteArrayInputStream(bytes))
        }
    }
}
