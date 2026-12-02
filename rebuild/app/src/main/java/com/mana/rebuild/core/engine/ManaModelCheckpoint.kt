package com.mana.rebuild.core.engine

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** Validated parameters exported by MANA Model Lab in the native MANAMDL1 format. */
class ManaModelCheckpoint private constructor(
    val config: Config,
    private val parameters: Map<String, FloatArray>
) {
    data class Config(
        val vocabularySize: Int,
        val contextLength: Int,
        val modelWidth: Int,
        val attentionHeads: Int,
        val layerCount: Int,
        val feedForwardWidth: Int,
        val trainingSteps: Long,
        val seed: Long,
        val trainLoss: Float,
        val validationLoss: Float
    )

    fun tensor(name: String): FloatArray =
        parameters[name]?.copyOf() ?: throw IllegalArgumentException("Unknown MANA model tensor: $name")

    fun tensorNames(): Set<String> = parameters.keys.toSet()

    companion object {
        private val MAGIC = "MANAMDL1".toByteArray(StandardCharsets.US_ASCII)
        private const val FORMAT_VERSION = 1
        private const val HEADER_BYTES = 60
        private const val MAX_FILE_BYTES = 16 * 1024 * 1024
        private const val MAX_NAME_BYTES = 128
        private const val MAX_PARAMETERS = 2_000_000

        /** Reads and validates the entire checkpoint before exposing any parameter. */
        fun read(input: InputStream): ManaModelCheckpoint {
            val bytes = readBounded(input)
            require(bytes.size >= HEADER_BYTES) { "MANA checkpoint is shorter than its header" }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(MAGIC.size)
            buffer.get(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid MANA checkpoint magic" }

            val version = buffer.int
            require(version == FORMAT_VERSION) { "Unsupported MANA checkpoint version: $version" }
            val vocab = buffer.int
            val context = buffer.int
            val width = buffer.int
            val heads = buffer.int
            val layers = buffer.int
            val feedForward = buffer.int
            val tensorCount = buffer.int
            val parameterCount = buffer.int
            val trainingSteps = buffer.int.toLong() and 0xffff_ffffL
            val seed = buffer.int.toLong() and 0xffff_ffffL
            val trainLoss = buffer.float
            val validationLoss = buffer.float

            require(vocab == 260 && context == 128 && width == 32 &&
                heads == 4 && layers == 2 && feedForward == 64) {
                "Checkpoint architecture does not match MANA micro-model v1"
            }
            require(tensorCount == 29) { "Unexpected MANA tensor count: $tensorCount" }
            require(parameterCount in 1..MAX_PARAMETERS) { "Invalid MANA parameter count" }
            require(trainingSteps > 0) { "Checkpoint has no completed training steps" }
            require(trainLoss.isFinite() && trainLoss >= 0f &&
                validationLoss.isFinite() && validationLoss >= 0f) {
                "Checkpoint contains invalid training metrics"
            }

            val expected = expectedTensorShapes()
            val expectedParameters = expected.values.sumOf { shape -> shape.fold(1L) { acc, dim -> acc * dim.toLong() } }
            require(parameterCount.toLong() == expectedParameters) { "Checkpoint parameter count does not match architecture" }

            val tensors = LinkedHashMap<String, FloatArray>(tensorCount)
            var seenParameters = 0
            for ((expectedName, expectedShape) in expected) {
                require(buffer.remaining() >= 3) { "Truncated tensor record header" }
                val nameLength = buffer.short.toInt() and 0xffff
                require(nameLength in 1..MAX_NAME_BYTES && buffer.remaining() >= nameLength + 1) {
                    "Invalid tensor name length"
                }
                val nameBytes = ByteArray(nameLength)
                buffer.get(nameBytes)
                val name = String(nameBytes, StandardCharsets.UTF_8)
                require(name.matches(Regex("[A-Za-z0-9_.]+"))) { "Invalid tensor name encoding" }
                require(name == expectedName) { "Unexpected tensor order/name: $name, expected $expectedName" }

                val rank = buffer.get().toInt() and 0xff
                require(rank == expectedShape.size) { "Invalid rank for tensor $name" }
                require(buffer.remaining() >= rank * 4) { "Truncated dimensions for tensor $name" }
                val shape = IntArray(rank) { buffer.int }
                require(shape.contentEquals(expectedShape)) { "Invalid shape for tensor $name" }
                val countLong = shape.fold(1L) { acc, dim ->
                    require(dim > 0) { "Non-positive tensor dimension" }
                    acc * dim.toLong()
                }
                require(countLong <= MAX_PARAMETERS && countLong <= Int.MAX_VALUE) {
                    "Tensor $name exceeds the element limit"
                }
                val count = countLong.toInt()
                require(buffer.remaining() >= count * 4L) { "Truncated values for tensor $name" }

                val values = FloatArray(count)
                for (i in values.indices) {
                    val value = buffer.float
                    require(value.isFinite()) { "Tensor $name contains NaN or Infinity" }
                    values[i] = value
                }
                seenParameters += count
                tensors[name] = values
            }

            require(seenParameters == parameterCount) { "Parameter count mismatch" }
            require(!buffer.hasRemaining()) { "Unexpected trailing bytes in MANA checkpoint" }

            return ManaModelCheckpoint(
                Config(vocab, context, width, heads, layers, feedForward,
                    trainingSteps, seed, trainLoss, validationLoss),
                tensors
            )
        }

        private fun readBounded(input: InputStream): ByteArray {
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE_BYTES) { "MANA checkpoint exceeds the file size limit" }
                output.write(chunk, 0, count)
            }
            return output.toByteArray()
        }

        internal fun expectedTensorShapes(): LinkedHashMap<String, IntArray> {
            val result = linkedMapOf(
                "tok_emb.weight" to intArrayOf(260, 32),
                "pos_emb.weight" to intArrayOf(128, 32)
            )
            repeat(2) { index ->
                val prefix = "blocks.$index."
                result[prefix + "ln1.weight"] = intArrayOf(32)
                result[prefix + "ln1.bias"] = intArrayOf(32)
                result[prefix + "attn.qkv.weight"] = intArrayOf(96, 32)
                result[prefix + "attn.qkv.bias"] = intArrayOf(96)
                result[prefix + "attn.proj.weight"] = intArrayOf(32, 32)
                result[prefix + "attn.proj.bias"] = intArrayOf(32)
                result[prefix + "ln2.weight"] = intArrayOf(32)
                result[prefix + "ln2.bias"] = intArrayOf(32)
                result[prefix + "fc1.weight"] = intArrayOf(64, 32)
                result[prefix + "fc1.bias"] = intArrayOf(64)
                result[prefix + "fc2.weight"] = intArrayOf(32, 64)
                result[prefix + "fc2.bias"] = intArrayOf(32)
            }
            result["ln_f.weight"] = intArrayOf(32)
            result["ln_f.bias"] = intArrayOf(32)
            result["lm_head.weight"] = intArrayOf(260, 32)
            return result
        }
    }
}
