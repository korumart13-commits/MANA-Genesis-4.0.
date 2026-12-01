package com.mana.rebuild.core.engine

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Deterministic Float32 CPU operators. This is a reference backend, not yet a language model.
 */
object ManaCpuOps {
    fun add(left: ManaTensor, right: ManaTensor): ManaTensor {
        require(left.shape.contentEquals(right.shape)) { "Add requires identical shapes" }
        val a = left.rawValues()
        val b = right.rawValues()
        return ManaTensor(left.shape, FloatArray(left.size) { i -> a[i] + b[i] })
    }

    fun matmul(left: ManaTensor, right: ManaTensor): ManaTensor {
        require(left.rank == 2 && right.rank == 2) { "Matmul currently supports rank-2 tensors" }
        val m = left.shape[0]
        val k = left.shape[1]
        val n = right.shape[1]
        require(k == right.shape[0]) { "Matmul inner dimensions must match" }
        val a = left.rawValues()
        val b = right.rawValues()
        val out = FloatArray(m * n)
        for (row in 0 until m) {
            for (inner in 0 until k) {
                val value = a[row * k + inner]
                for (column in 0 until n) {
                    out[row * n + column] += value * b[inner * n + column]
                }
            }
        }
        return ManaTensor(intArrayOf(m, n), out)
    }

    fun relu(input: ManaTensor): ManaTensor {
        val values = input.rawValues()
        return ManaTensor(input.shape, FloatArray(input.size) { i -> max(0f, values[i]) })
    }

    /** Applies numerically stable softmax independently to each final-dimension row. */
    fun softmaxLastDimension(input: ManaTensor): ManaTensor {
        val width = input.shape.last()
        val rows = input.size / width
        val source = input.rawValues()
        val output = FloatArray(input.size)
        for (row in 0 until rows) {
            val offset = row * width
            var maxValue = Float.NEGATIVE_INFINITY
            for (i in 0 until width) maxValue = max(maxValue, source[offset + i])
            var sum = 0.0
            for (i in 0 until width) {
                val value = exp((source[offset + i] - maxValue).toDouble()).toFloat()
                output[offset + i] = value
                sum += value.toDouble()
            }
            for (i in 0 until width) output[offset + i] = (output[offset + i] / sum).toFloat()
        }
        return ManaTensor(input.shape, output)
    }

    /** Layer normalization over the final dimension. */
    fun layerNormLastDimension(input: ManaTensor, epsilon: Float = 1e-5f): ManaTensor {
        require(epsilon > 0f)
        val width = input.shape.last()
        val rows = input.size / width
        val source = input.rawValues()
        val output = FloatArray(input.size)
        for (row in 0 until rows) {
            val offset = row * width
            var mean = 0.0
            for (i in 0 until width) mean += source[offset + i].toDouble()
            mean /= width
            var variance = 0.0
            for (i in 0 until width) {
                val delta = source[offset + i].toDouble() - mean
                variance += delta * delta
            }
            variance /= width
            val inverseStd = 1.0 / sqrt(variance + epsilon.toDouble())
            for (i in 0 until width) {
                output[offset + i] = ((source[offset + i].toDouble() - mean) * inverseStd).toFloat()
            }
        }
        return ManaTensor(input.shape, output)
    }
}
