package com.mana.rebuild.core.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ManaCpuOpsTest {
    @Test fun tensorCopiesInputAndOutputStorage() {
        val source = floatArrayOf(1f, 2f)
        val tensor = ManaTensor(intArrayOf(2), source)
        source[0] = 99f
        val exported = tensor.values()
        exported[1] = 99f
        assertArrayEquals(floatArrayOf(1f, 2f), tensor.values(), 0f)
    }

    @Test fun matrixMultiplicationProducesExpectedResult() {
        val a = ManaTensor.matrix(2, 3, floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f))
        val b = ManaTensor.matrix(3, 2, floatArrayOf(7f, 8f, 9f, 10f, 11f, 12f))
        val result = ManaCpuOps.matmul(a, b)
        assertArrayEquals(floatArrayOf(58f, 64f, 139f, 154f), result.values(), 0.0001f)
        assertArrayEquals(intArrayOf(2, 2), result.shape)
    }

    @Test fun addRejectsMismatchedShapes() {
        val a = ManaTensor.vector(1f, 2f)
        val b = ManaTensor.vector(1f, 2f, 3f)
        assertThrows(IllegalArgumentException::class.java) { ManaCpuOps.add(a, b) }
    }

    @Test fun softmaxIsStableAndRowsSumToOne() {
        val input = ManaTensor.matrix(2, 2, floatArrayOf(1000f, 1001f, -1000f, -1000f))
        val result = ManaCpuOps.softmaxLastDimension(input).values()
        assertEquals(1f, result[0] + result[1], 0.0001f)
        assertEquals(1f, result[2] + result[3], 0.0001f)
        assertEquals(0.2689f, result[0], 0.001f)
        assertEquals(0.5f, result[2], 0.0001f)
    }

    @Test fun reluClampsNegativeValues() {
        assertArrayEquals(floatArrayOf(0f, 0f, 2f), ManaCpuOps.relu(ManaTensor.vector(-2f, 0f, 2f)).values(), 0f)
    }

    @Test fun layerNormCentersSingleRow() {
        val result = ManaCpuOps.layerNormLastDimension(ManaTensor.vector(1f, 2f, 3f)).values()
        assertEquals(0f, result.average().toFloat(), 0.0001f)
    }
}
