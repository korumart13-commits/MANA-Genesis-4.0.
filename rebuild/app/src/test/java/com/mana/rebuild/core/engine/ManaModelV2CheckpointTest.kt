package com.mana.rebuild.core.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class ManaModelV2CheckpointTest {
    private data class Fixture(val bytes: ByteArray, val tokenizerHash: String)

    private fun fixture(
        extraPayload: ByteArray = byteArrayOf(),
        maxKvCacheBytes: Long = 1024 * 1024
    ): Fixture {
        val config = ManaModelV2Checkpoint.Config(
            vocabularySize = 260,
            contextLength = 16,
            modelWidth = 16,
            layerCount = 1,
            queryHeads = 4,
            keyValueHeads = 2,
            feedForwardWidth = 32,
            bytesPerWeight = 4,
            maxWeightBytes = 1024 * 1024,
            maxKvCacheBytes = maxKvCacheBytes
        )
        val shapes = ManaModelV2Checkpoint.expectedTensorShapes(config)
        val parameterCount = config.estimatedParameterCount()
        val payloadSize = parameterCount.toInt() * 4
        val payloadBuffer = ByteBuffer.allocate(payloadSize).order(ByteOrder.LITTLE_ENDIAN)
        var valueIndex = 0
        for ((name, shape) in shapes) {
            val elements = shape.fold(1) { acc, dim -> acc * dim }
            repeat(elements) {
                val value = if (name.endsWith("norm.weight")) {
                    1f
                } else {
                    ((valueIndex % 13) - 6) * 0.001f
                }
                payloadBuffer.putFloat(value)
                valueIndex++
            }
        }
        val payload = payloadBuffer.array() + extraPayload
        val tokenizerHash = "a".repeat(64)
        val tensors = JSONArray()
        var offset = 0L
        for ((name, shape) in shapes) {
            val elements = shape.fold(1L) { acc, dim -> acc * dim }
            val byteCount = elements * 4L
            tensors.put(
                JSONObject()
                    .put("name", name)
                    .put("shape", JSONArray(shape.toList()))
                    .put("offset", offset)
                    .put("nbytes", byteCount)
            )
            offset += byteCount
        }
        val configJson = JSONObject()
            .put("vocab_size", config.vocabularySize)
            .put("context_length", config.contextLength)
            .put("model_width", config.modelWidth)
            .put("layer_count", config.layerCount)
            .put("query_heads", config.queryHeads)
            .put("key_value_heads", config.keyValueHeads)
            .put("feed_forward_width", config.feedForwardWidth)
            .put("bytes_per_weight", config.bytesPerWeight)
            .put("max_weight_bytes", config.maxWeightBytes)
            .put("max_kv_cache_bytes", config.maxKvCacheBytes)
        val header = JSONObject()
            .put("format", "MANAMDL2")
            .put("version", 2)
            .put("config", configJson)
            .put("dtype", "float32")
            .put("tokenizer_sha256", tokenizerHash)
            .put("parameter_count", parameterCount)
            .put("tensor_count", tensors.length())
            .put("payload_sha256", sha256(payload))
            .put("tensors", tensors)
        val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
        val output = ByteArrayOutputStream()
        output.write("MANAMDL2".toByteArray(Charsets.US_ASCII))
        output.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(headerBytes.size).array())
        output.write(headerBytes)
        output.write(payload)
        return Fixture(output.toByteArray(), tokenizerHash)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }

    @Test fun readsCheckpointAndRunsModel() {
        val fixture = fixture()
        val checkpoint = ManaModelV2Checkpoint.read(
            ByteArrayInputStream(fixture.bytes), fixture.tokenizerHash
        )
        assertEquals(260, checkpoint.config.vocabularySize)
        assertEquals(12, checkpoint.tensorNames().size)
        val externalCopy = checkpoint.tensor("token_embedding.weight")
        val originalValue = externalCopy[0]
        externalCopy[0] = 9f
        assertEquals(originalValue, checkpoint.tensor("token_embedding.weight")[0], 0f)
        val model = ManaModelV2(checkpoint)
        val logits = model.logits(intArrayOf(1, 4, 5))
        assertEquals(3, logits.size)
        assertTrue(logits.all { row -> row.size == 260 && row.all { it.isFinite() } })
    }

    @Test fun readsCheckpointWhenInputReturnsShortChunks() {
        val fixture = fixture()
        val shortReadInput = object : FilterInputStream(ByteArrayInputStream(fixture.bytes)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                super.read(buffer, offset, minOf(length, 7))
        }
        val checkpoint = ManaModelV2Checkpoint.read(shortReadInput, fixture.tokenizerHash)
        assertEquals(260, checkpoint.config.vocabularySize)
        assertEquals(12, checkpoint.tensorNames().size)
    }

    @Test fun rejectsTokenizerHashMismatch() {
        val fixture = fixture()
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture.bytes), "b".repeat(64))
        }
    }

    @Test fun rejectsPayloadChecksumMismatch() {
        val fixture = fixture()
        val corrupt = fixture.bytes.copyOf()
        corrupt[corrupt.lastIndex] = 1
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelV2Checkpoint.read(ByteArrayInputStream(corrupt))
        }
    }

    @Test fun rejectsTrailingPayloadBytes() {
        val fixture = fixture(extraPayload = byteArrayOf(1, 2, 3, 4))
        assertThrows(IllegalArgumentException::class.java) {
            ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture.bytes))
        }
    }

    @Test fun incrementalKvCacheMatchesFullSequenceLogits() {
        val model = ManaModelV2(ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture().bytes)))
        val tokens = intArrayOf(1, 4, 5, 6, 7)
        val cache = model.createKvCache()
        for (end in tokens.indices) {
            val incremental = model.nextTokenLogits(tokens[end], cache)
            val reference = model.logits(tokens.copyOfRange(0, end + 1)).last()
            assertEquals(reference.size, incremental.size)
            for (index in reference.indices) {
                assertEquals(reference[index], incremental[index], 1e-6f)
            }
        }
        assertEquals(tokens.size, cache.nextPosition)
    }

    @Test fun kvCacheRejectsWrongModelAndContextOverflow() {
        val first = ManaModelV2(ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture().bytes)))
        val second = ManaModelV2(ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture().bytes)))
        val foreignCache = first.createKvCache()
        assertThrows(IllegalArgumentException::class.java) {
            second.nextTokenLogits(1, foreignCache)
        }
        val cache = first.createKvCache()
        repeat(firstContextLength()) { first.nextTokenLogits(1, cache) }
        assertThrows(IllegalArgumentException::class.java) {
            first.nextTokenLogits(1, cache)
        }
    }

    private fun firstContextLength(): Int = 16

    @Test fun runtimeKvCacheQuotaIsReleasedOnClose() {
        val cacheBytes = 2L * 1L * 2L * 16L * 4L * 4L
        val model = ManaModelV2(
            ManaModelV2Checkpoint.read(
                ByteArrayInputStream(fixture(maxKvCacheBytes = cacheBytes).bytes)
            )
        )
        val first = model.createKvCache()
        assertThrows(IllegalArgumentException::class.java) {
            model.createKvCache()
        }
        first.close()
        first.close() // Closing twice is intentionally idempotent.
        val second = model.createKvCache()
        model.nextTokenLogits(1, second)
        second.close()
        assertThrows(IllegalStateException::class.java) {
            model.nextTokenLogits(1, second)
        }
    }

    @Test fun rejectsKvCacheBudgetAboveSafetyCeiling() {
        val config = ManaModelV2Checkpoint.Config(
            vocabularySize = 260,
            contextLength = 16,
            modelWidth = 16,
            layerCount = 1,
            queryHeads = 4,
            keyValueHeads = 2,
            feedForwardWidth = 32,
            bytesPerWeight = 4,
            maxWeightBytes = 1024 * 1024,
            maxKvCacheBytes = ManaModelV2Checkpoint.Config.MAX_KV_CACHE_BYTES + 1
        )
        assertThrows(IllegalArgumentException::class.java) { config.validate() }
    }

    @Test fun rejectsInvalidInputSequence() {
        val model = ManaModelV2(ManaModelV2Checkpoint.read(ByteArrayInputStream(fixture().bytes)))
        assertThrows(IllegalArgumentException::class.java) { model.logits(intArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { model.logits(intArrayOf(260)) }
        assertThrows(IllegalArgumentException::class.java) {
            model.logits(IntArray(17) { 4 })
        }
    }
}
