package com.mana.rebuild.core.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class ManaBrainEngineV2Test {
    private data class PairBytes(val checkpoint: ByteArray, val tokenizer: ByteArray)

    private fun validPair(withMerge: Boolean = false): PairBytes {
        val mergeArray = if (withMerge) JSONArray().put(JSONArray().put(112).put(112)) else JSONArray()
        val vocabSize = 260 + if (withMerge) 1 else 0
        val tokenizerJson = JSONObject()
            .put("format", "MANA-BPE-TOKENIZER-1")
            .put("base_vocab_size", 260)
            .put("vocab_size", vocabSize)
            .put("merges", mergeArray)
        val tokenizerBytes = (tokenizerJson.toString() + "\n").toByteArray(Charsets.UTF_8)
        val tokenizerHash = sha256(tokenizerBytes)
        val config = ManaModelV2Checkpoint.Config(
            vocabularySize = vocabSize,
            contextLength = 16,
            modelWidth = 16,
            layerCount = 1,
            queryHeads = 4,
            keyValueHeads = 2,
            feedForwardWidth = 32,
            bytesPerWeight = 4,
            maxWeightBytes = 1024 * 1024,
            maxKvCacheBytes = 1024 * 1024
        )
        val shapes = ManaModelV2Checkpoint.expectedTensorShapes(config)
        val count = config.estimatedParameterCount()
        val payload = ByteBuffer.allocate(count.toInt() * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        repeat(count.toInt()) { payload.putFloat(0f) }
        val payloadBytes = payload.array()
        val tensors = JSONArray()
        var offset = 0L
        shapes.forEach { (name, shape) ->
            val elements = shape.fold(1L) { acc, dim -> acc * dim }
            tensors.put(
                JSONObject()
                    .put("name", name)
                    .put("shape", JSONArray(shape.toList()))
                    .put("offset", offset)
                    .put("nbytes", elements * 4L)
            )
            offset += elements * 4L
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
            .put("parameter_count", count)
            .put("tensor_count", tensors.length())
            .put("payload_sha256", sha256(payloadBytes))
            .put("tensors", tensors)
        val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
        val checkpointOutput = ByteArrayOutputStream()
        checkpointOutput.write("MANAMDL2".toByteArray(Charsets.US_ASCII))
        checkpointOutput.write(
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(headerBytes.size).array()
        )
        checkpointOutput.write(headerBytes)
        checkpointOutput.write(payloadBytes)
        return PairBytes(checkpointOutput.toByteArray(), tokenizerBytes)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }

    @Test fun loadsV2AsActiveRuntimeAndRunsLocalGeneration() {
        val pair = validPair()
        val engine = ManaBrainEngine()
        val result = engine.loadV2(
            ByteArrayInputStream(pair.checkpoint),
            ByteArrayInputStream(pair.tokenizer)
        )
        assertTrue(result is ManaBrainEngine.V2LoadResult.Loaded)
        assertTrue(engine.isReady)
        assertEquals(2, engine.modelVersion)
        assertEquals(16, engine.contextLength)
        assertEquals(260, engine.v2Config?.vocabularySize)
        assertEquals("", engine.generateText("MANA", maxNewTokens = 2, topK = 1))
    }

    @Test fun installerPublishesImmutablePairAndRollbackRestoresPreviousVersion() {
        val directory = Files.createTempDirectory("mana-v2-install").toFile()
        try {
            val installer = ManaModelV2Installer(directory)
            val first = validPair()
            val firstResult = installer.install(
                ByteArrayInputStream(first.checkpoint),
                ByteArrayInputStream(first.tokenizer)
            )
            assertTrue(firstResult is ManaModelV2Installer.InstallResult.Installed)
            val firstDirectory = ManaModelV2Installer.activeVersionDirectory(directory)!!

            val second = validPair(withMerge = true)
            val secondResult = installer.install(
                ByteArrayInputStream(second.checkpoint),
                ByteArrayInputStream(second.tokenizer)
            )
            assertTrue(secondResult is ManaModelV2Installer.InstallResult.Installed)
            val secondDirectory = ManaModelV2Installer.activeVersionDirectory(directory)!!
            assertTrue(firstDirectory.name != secondDirectory.name)

            assertTrue(installer.rollback())
            val rolledBack = ManaModelV2Installer.activeVersionDirectory(directory)!!
            assertEquals(firstDirectory.name, rolledBack.name)
            assertTrue(File(rolledBack, ManaModelV2Installer.CHECKPOINT_FILE).isFile)
            assertTrue(File(rolledBack, ManaModelV2Installer.TOKENIZER_FILE).isFile)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun rejectedInstallDoesNotChangeActiveVersionPointer() {
        val directory = Files.createTempDirectory("mana-v2-install-reject").toFile()
        try {
            val installer = ManaModelV2Installer(directory)
            val first = validPair()
            assertTrue(installer.install(
                ByteArrayInputStream(first.checkpoint),
                ByteArrayInputStream(first.tokenizer)
            ) is ManaModelV2Installer.InstallResult.Installed)
            val pointer = File(directory, ManaModelV2Installer.ACTIVE_POINTER).readText()
            val corrupt = first.checkpoint.copyOf().also { it[0] = 0 }
            assertTrue(installer.install(
                ByteArrayInputStream(corrupt),
                ByteArrayInputStream(first.tokenizer)
            ) is ManaModelV2Installer.InstallResult.Rejected)
            assertEquals(pointer, File(directory, ManaModelV2Installer.ACTIVE_POINTER).readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun invalidV2CandidateDoesNotReplaceCurrentV2Runtime() {
        val pair = validPair()
        val engine = ManaBrainEngine()
        assertTrue(engine.loadV2(
            ByteArrayInputStream(pair.checkpoint),
            ByteArrayInputStream(pair.tokenizer)
        ) is ManaBrainEngine.V2LoadResult.Loaded)
        val broken = pair.checkpoint.copyOf().also { it[0] = 0 }
        val rejected = engine.loadV2(
            ByteArrayInputStream(broken),
            ByteArrayInputStream(pair.tokenizer)
        )
        assertTrue(rejected is ManaBrainEngine.V2LoadResult.Rejected)
        assertEquals(2, engine.modelVersion)
        assertEquals(16, engine.contextLength)
    }
}
