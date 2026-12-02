package com.mana.rebuild.core.engine

import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Strict reader for Python-exported MANAMDL2 FP32 checkpoints. */
class ManaModelV2Checkpoint private constructor(
    val config: Config,
    val tokenizerSha256: String,
    private val parameters: Map<String, FloatArray>
) {
    data class Config(
        val vocabularySize: Int,
        val contextLength: Int,
        val modelWidth: Int,
        val layerCount: Int,
        val queryHeads: Int,
        val keyValueHeads: Int,
        val feedForwardWidth: Int,
        val bytesPerWeight: Int,
        val maxWeightBytes: Long,
        val maxKvCacheBytes: Long
    ) {
        val headWidth: Int get() = modelWidth / queryHeads
        val groups: Int get() = queryHeads / keyValueHeads

        fun estimatedParameterCount(): Long {
            val width = modelWidth.toLong()
            val head = headWidth.toLong()
            val embedding = 2L * vocabularySize * width
            val attention = 2L * width * width + 2L * width * keyValueHeads * head
            val mlp = 3L * width * feedForwardWidth
            return embedding + layerCount.toLong() * (attention + mlp + 2L * width) + width
        }

        fun estimatedKvCacheBytes(): Long =
            2L * layerCount * keyValueHeads * contextLength * headWidth * 4L

        fun validate() {
            require(vocabularySize >= 260) { "Vocabulary must include byte fallback tokens" }
            require(contextLength in 16..32768) { "Context length must fit the MANA prompt prefix" }
            require(modelWidth in 1..4096 && layerCount in 1..64) {
                "Model dimensions exceed safety limits"
            }
            require(queryHeads > 0 && keyValueHeads > 0) { "Attention head counts must be positive" }
            require(modelWidth % queryHeads == 0) { "Model width must divide query heads" }
            require(queryHeads % keyValueHeads == 0) { "Query heads must divide KV heads" }
            require(headWidth % 2 == 0) { "RoPE head width must be even" }
            require(feedForwardWidth > 0 && bytesPerWeight == 4) {
                "MANAMDL2 currently supports FP32 weights only"
            }
            require(maxWeightBytes in 1..MAX_WEIGHT_BYTES) { "Invalid weight budget" }
            require(maxKvCacheBytes > 0) { "Invalid KV cache budget" }
            require(estimatedParameterCount() * 4L <= maxWeightBytes) {
                "Model weights exceed configured budget"
            }
            require(estimatedKvCacheBytes() <= maxKvCacheBytes) {
                "KV cache exceeds configured budget"
            }
        }

        companion object {
            const val MAX_WEIGHT_BYTES = 512L * 1024L * 1024L
        }
    }

    /** Public callers receive a copy so model weights cannot be mutated externally. */
    fun tensor(name: String): FloatArray =
        parameters[name]?.copyOf()
            ?: throw IllegalArgumentException("Unknown MANA v2 tensor: " + name)

    /** Runtime-only immutable view; inference never mutates checkpoint weight arrays. */
    internal fun tensorView(name: String): FloatArray =
        parameters[name]
            ?: throw IllegalArgumentException("Unknown MANA v2 tensor: " + name)

    fun tensorNames(): Set<String> = parameters.keys.toSet()

    companion object {
        private val MAGIC = "MANAMDL2".toByteArray(StandardCharsets.US_ASCII)
        private const val FORMAT = "MANAMDL2"
        private const val VERSION = 2
        private const val MAX_HEADER_BYTES = 1024 * 1024
        private const val MAX_FILE_BYTES = 512 * 1024 * 1024 + MAX_HEADER_BYTES + 12
        private val HASH_PATTERN = Regex("^[0-9a-f]{64}$")
        private val HEADER_KEYS = setOf(
            "format", "version", "config", "dtype", "tokenizer_sha256",
            "parameter_count", "tensor_count", "payload_sha256", "tensors"
        )
        private val CONFIG_KEYS = setOf(
            "vocab_size", "context_length", "model_width", "layer_count",
            "query_heads", "key_value_heads", "feed_forward_width",
            "bytes_per_weight", "max_weight_bytes", "max_kv_cache_bytes"
        )

        fun read(input: InputStream, expectedTokenizerSha256: String? = null): ManaModelV2Checkpoint {
            var totalBytes = 0L
            fun readExact(target: ByteArray) {
                var offset = 0
                while (offset < target.size) {
                    val count = input.read(target, offset, target.size - offset)
                    if (count < 0) throw IllegalArgumentException("Truncated MANAMDL2 checkpoint")
                    if (count == 0) continue
                    offset += count
                    totalBytes += count
                    require(totalBytes <= MAX_FILE_BYTES.toLong()) {
                        "MANAMDL2 checkpoint exceeds file size limit"
                    }
                }
            }

            val prefix = ByteArray(12)
            readExact(prefix)
            val prefixBuffer = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(MAGIC.size)
            prefixBuffer.get(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid MANAMDL2 magic" }
            val headerLength = prefixBuffer.int
            require(headerLength in 2..MAX_HEADER_BYTES) { "Invalid MANAMDL2 header length" }
            val headerBytes = ByteArray(headerLength)
            readExact(headerBytes)
            val header = try {
                JSONObject(String(headerBytes, StandardCharsets.UTF_8))
            } catch (error: Exception) {
                throw IllegalArgumentException("Invalid MANAMDL2 header JSON", error)
            }
            require(header.keys().asSequence().toSet() == HEADER_KEYS) {
                "MANAMDL2 header fields do not match schema"
            }
            require(header.getString("format") == FORMAT && header.getInt("version") == VERSION) {
                "Unsupported MANAMDL2 format/version"
            }
            require(header.getString("dtype") == "float32") { "Unsupported MANAMDL2 dtype" }

            val tokenizerHash = header.getString("tokenizer_sha256")
            require(HASH_PATTERN.matches(tokenizerHash)) { "Invalid tokenizer SHA-256" }
            if (expectedTokenizerSha256 != null) {
                require(HASH_PATTERN.matches(expectedTokenizerSha256)) {
                    "Expected tokenizer hash must be lowercase SHA-256"
                }
                require(tokenizerHash == expectedTokenizerSha256) {
                    "Checkpoint tokenizer hash does not match loaded tokenizer"
                }
            }

            val configJson = header.getJSONObject("config")
            require(configJson.keys().asSequence().toSet() == CONFIG_KEYS) {
                "MANAMDL2 config fields do not match schema"
            }
            val config = Config(
                vocabularySize = configJson.getInt("vocab_size"),
                contextLength = configJson.getInt("context_length"),
                modelWidth = configJson.getInt("model_width"),
                layerCount = configJson.getInt("layer_count"),
                queryHeads = configJson.getInt("query_heads"),
                keyValueHeads = configJson.getInt("key_value_heads"),
                feedForwardWidth = configJson.getInt("feed_forward_width"),
                bytesPerWeight = configJson.getInt("bytes_per_weight"),
                maxWeightBytes = configJson.getLong("max_weight_bytes"),
                maxKvCacheBytes = configJson.getLong("max_kv_cache_bytes")
            )
            config.validate()

            val payloadHash = header.getString("payload_sha256")
            require(HASH_PATTERN.matches(payloadHash)) { "Invalid payload SHA-256" }
            val tensorArray = header.getJSONArray("tensors")
            val tensorCount = header.getInt("tensor_count")
            require(tensorCount == tensorArray.length()) { "Tensor count mismatch" }
            val expected = expectedTensorShapes(config)
            require(tensorCount == expected.size) { "Tensor count does not match model architecture" }
            val parameterCount = header.getLong("parameter_count")
            require(parameterCount == config.estimatedParameterCount()) {
                "Parameter count does not match model configuration"
            }

            val payloadDigest = MessageDigest.getInstance("SHA-256")
            val values = LinkedHashMap<String, FloatArray>(tensorCount)
            var payloadBytes = 0L
            var seenParameters = 0L
            val chunk = ByteArray(64 * 1024)
            expected.entries.forEachIndexed { index, expectedEntry ->
                val meta = tensorArray.getJSONObject(index)
                require(meta.keys().asSequence().toSet() == setOf("name", "shape", "offset", "nbytes")) {
                    "Invalid tensor metadata schema"
                }
                val name = meta.getString("name")
                require(name == expectedEntry.key) {
                    "Unexpected tensor order/name: " + name + ", expected " + expectedEntry.key
                }
                val shapeArray = meta.getJSONArray("shape")
                val expectedShape = expectedEntry.value
                require(shapeArray.length() == expectedShape.size) { "Invalid tensor rank for " + name }
                val shape = IntArray(shapeArray.length()) { shapeArray.getInt(it) }
                require(shape.contentEquals(expectedShape)) { "Invalid tensor shape for " + name }
                val elements = shape.fold(1L) { acc, dim ->
                    require(dim > 0) { "Non-positive tensor dimension" }
                    Math.multiplyExact(acc, dim.toLong())
                }
                val expectedBytes = Math.multiplyExact(elements, 4L)
                val offset = meta.getLong("offset")
                val byteLength = meta.getLong("nbytes")
                require(offset == payloadBytes && byteLength == expectedBytes) {
                    "Invalid tensor offset/length for " + name
                }
                require(payloadBytes + expectedBytes <= config.maxWeightBytes &&
                    payloadBytes + expectedBytes <= MAX_WEIGHT_BYTES
                ) { "MANAMDL2 payload exceeds configured weight budget" }

                val tensor = FloatArray(elements.toInt())
                var elementOffset = 0
                var remainingBytes = expectedBytes
                while (remainingBytes > 0) {
                    val count = minOf(chunk.size.toLong(), remainingBytes).toInt()
                    readExact(if (count == chunk.size) chunk else ByteArray(count))
                    val source = if (count == chunk.size) chunk else chunk.copyOf(count)
                    payloadDigest.update(source, 0, count)
                    val view = ByteBuffer.wrap(source, 0, count).order(ByteOrder.LITTLE_ENDIAN)
                    while (view.remaining() >= 4) {
                        val value = view.float
                        require(value.isFinite()) { "Tensor " + name + " contains NaN or Infinity" }
                        tensor[elementOffset++] = value
                    }
                    remainingBytes -= count
                    payloadBytes += count
                }
                require(elementOffset == tensor.size) { "Invalid tensor byte alignment for " + name }
                values[name] = tensor
                seenParameters += elements
            }
            require(seenParameters == parameterCount) { "MANAMDL2 parameter count mismatch" }
            require(input.read() == -1) { "MANAMDL2 checkpoint contains trailing bytes" }
            require(hex(payloadDigest.digest()) == payloadHash) {
                "MANAMDL2 payload checksum mismatch"
            }
            return ManaModelV2Checkpoint(config, tokenizerHash, values)
        }

        internal fun expectedTensorShapes(config: Config): LinkedHashMap<String, IntArray> {
            val width = config.modelWidth
            val kvWidth = config.keyValueHeads * config.headWidth
            val result = linkedMapOf(
                "token_embedding.weight" to intArrayOf(config.vocabularySize, width)
            )
            repeat(config.layerCount) { index ->
                val prefix = "layers." + index + "."
                result[prefix + "attention_norm.weight"] = intArrayOf(width)
                result[prefix + "attention.q_proj.weight"] = intArrayOf(width, width)
                result[prefix + "attention.k_proj.weight"] = intArrayOf(kvWidth, width)
                result[prefix + "attention.v_proj.weight"] = intArrayOf(kvWidth, width)
                result[prefix + "attention.o_proj.weight"] = intArrayOf(width, width)
                result[prefix + "ffn_norm.weight"] = intArrayOf(width)
                result[prefix + "feed_forward.gate_proj.weight"] = intArrayOf(config.feedForwardWidth, width)
                result[prefix + "feed_forward.up_proj.weight"] = intArrayOf(config.feedForwardWidth, width)
                result[prefix + "feed_forward.down_proj.weight"] = intArrayOf(width, config.feedForwardWidth)
            }
            result["final_norm.weight"] = intArrayOf(width)
            result["lm_head.weight"] = intArrayOf(config.vocabularySize, width)
            return result
        }

        private fun readBounded(input: InputStream): ByteArray {
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE_BYTES) { "MANAMDL2 checkpoint exceeds file size limit" }
                output.write(chunk, 0, count)
            }
            return output.toByteArray()
        }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
    }
}
