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

    private fun packageBytes(pair: PairBytes): ByteArray {
        val payload = pair.tokenizer + pair.checkpoint
        val header = JSONObject()
            .put("format", "MANAPKG2")
            .put("version", 2)
            .put("tokenizer_length", pair.tokenizer.size)
            .put("checkpoint_length", pair.checkpoint.size)
            .put("tokenizer_sha256", sha256(pair.tokenizer))
            .put("checkpoint_sha256", sha256(pair.checkpoint))
            .put("payload_sha256", sha256(payload))
        val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
        return ByteArrayOutputStream().apply {
            write("MANAPKG2".toByteArray(Charsets.US_ASCII))
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(headerBytes.size).array())
            write(headerBytes)
            write(payload)
        }.toByteArray()
    }

    @Test fun packageInstallerAcceptsShortReadsFromDocumentProviderStreams() {
        val directory = Files.createTempDirectory("mana-v2-short-read").toFile()
        try {
            val packageBytes = packageBytes(validPair(withMerge = true))
            val chunked = object : java.io.InputStream() {
                private val delegate = ByteArrayInputStream(packageBytes)
                override fun read(): Int = delegate.read()
                override fun read(target: ByteArray, offset: Int, length: Int): Int =
                    delegate.read(target, offset, minOf(length, 7))
            }
            val result = ManaModelV2Installer(directory).installPackage(chunked)
            assertTrue(result is ManaModelV2Installer.InstallResult.Installed)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun packageInstallerRejectsTruncatedPayload() {
        val directory = Files.createTempDirectory("mana-v2-truncated").toFile()
        try {
            val bytes = packageBytes(validPair()).dropLast(3).toByteArray()
            val result = ManaModelV2Installer(directory).installPackage(
                ByteArrayInputStream(bytes)
            )
            assertTrue(result is ManaModelV2Installer.InstallResult.Rejected)
            assertTrue(!File(directory, ManaModelV2Installer.ACTIVE_POINTER).exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun singleFilePackageInstallsAndActivatesV2Pair() {
        val directory = Files.createTempDirectory("mana-v2-package").toFile()
        try {
            val installer = ManaModelV2Installer(directory)
            val pair = validPair(withMerge = true)
            val result = installer.installPackage(ByteArrayInputStream(packageBytes(pair)))
            assertTrue(result is ManaModelV2Installer.InstallResult.Installed)
            val active = ManaModelV2Installer.activeVersionDirectory(directory)!!
            val engine = ManaBrainEngine()
            val loaded = engine.loadV2(
                java.io.FileInputStream(File(active, ManaModelV2Installer.CHECKPOINT_FILE)),
                java.io.FileInputStream(File(active, ManaModelV2Installer.TOKENIZER_FILE))
            )
            assertTrue(loaded is ManaBrainEngine.V2LoadResult.Loaded)
            assertEquals(2, engine.modelVersion)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun corruptedSingleFilePackageDoesNotChangeActivePointer() {
        val directory = Files.createTempDirectory("mana-v2-package-corrupt").toFile()
        try {
            val installer = ManaModelV2Installer(directory)
            val pair = validPair()
            assertTrue(installer.installPackage(
                ByteArrayInputStream(packageBytes(pair))
            ) is ManaModelV2Installer.InstallResult.Installed)
            val pointer = File(directory, ManaModelV2Installer.ACTIVE_POINTER).readText()
            val damaged = packageBytes(validPair(withMerge = true)).copyOf().also {
                it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
            }
            assertTrue(installer.installPackage(
                ByteArrayInputStream(damaged)
            ) is ManaModelV2Installer.InstallResult.Rejected)
            assertEquals(pointer, File(directory, ManaModelV2Installer.ACTIVE_POINTER).readText())
        } finally {
            directory.deleteRecursively()
        }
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
