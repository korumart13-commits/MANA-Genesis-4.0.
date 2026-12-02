package com.mana.rebuild.core.engine

import kotlin.math.exp
import kotlin.math.sqrt
import java.util.Random

/**
 * Straightforward Float32 CPU inference for MANAMDL2.
 *
 * This reference runtime prioritizes transparent math and parity testing over speed.
 * It has no network, filesystem, native-code, or automatic model activation behavior.
 */
class ManaModelV2(private val checkpoint: ManaModelV2Checkpoint) {
    private val config = checkpoint.config
    private val width = config.modelWidth
    private val headWidth = config.headWidth
    private val queryHeads = config.queryHeads
    private val kvHeads = config.keyValueHeads
    private val groups = config.groups
    private val vocab = config.vocabularySize
    private val tokenEmbedding = checkpoint.tensorView("token_embedding.weight")
    private val finalNorm = checkpoint.tensorView("final_norm.weight")
    private val lmHead = checkpoint.tensorView("lm_head.weight")
    private val layers = (0 until config.layerCount).map { index ->
        val prefix = "layers." + index + "."
        LayerWeights(
            attentionNorm = checkpoint.tensorView(prefix + "attention_norm.weight"),
            q = checkpoint.tensorView(prefix + "attention.q_proj.weight"),
            k = checkpoint.tensorView(prefix + "attention.k_proj.weight"),
            v = checkpoint.tensorView(prefix + "attention.v_proj.weight"),
            o = checkpoint.tensorView(prefix + "attention.o_proj.weight"),
            ffnNorm = checkpoint.tensorView(prefix + "ffn_norm.weight"),
            gate = checkpoint.tensorView(prefix + "feed_forward.gate_proj.weight"),
            up = checkpoint.tensorView(prefix + "feed_forward.up_proj.weight"),
            down = checkpoint.tensorView(prefix + "feed_forward.down_proj.weight")
        )
    }

    private data class LayerWeights(
        val attentionNorm: FloatArray,
        val q: FloatArray,
        val k: FloatArray,
        val v: FloatArray,
        val o: FloatArray,
        val ffnNorm: FloatArray,
        val gate: FloatArray,
        val up: FloatArray,
        val down: FloatArray
    )

    init {
        config.validate()
    }

    /** Returns logits for every position: [sequenceLength, vocabularySize]. */
    fun logits(tokens: IntArray): Array<FloatArray> {
        require(tokens.isNotEmpty()) { "At least one input token is required" }
        require(tokens.size <= config.contextLength) { "Input exceeds model context length" }
        require(tokens.all { it in 0 until vocab }) { "Input contains an unknown token ID" }

        var hidden = Array(tokens.size) { position ->
            val offset = tokens[position] * width
            FloatArray(width) { column -> tokenEmbedding[offset + column] }
        }
        for (layer in layers) {
            val normalized = Array(hidden.size) { position ->
                rmsNorm(hidden[position], layer.attentionNorm)
            }
            val q = Array(hidden.size) { position ->
                linear(normalized[position], layer.q, queryHeads * headWidth)
            }
            val k = Array(hidden.size) { position ->
                linear(normalized[position], layer.k, kvHeads * headWidth)
            }
            val v = Array(hidden.size) { position ->
                linear(normalized[position], layer.v, kvHeads * headWidth)
            }
            for (position in hidden.indices) {
                applyRope(q[position], position, queryHeads)
                applyRope(k[position], position, kvHeads)
            }

            val attended = Array(hidden.size) { position ->
                val output = FloatArray(width)
                for (queryHead in 0 until queryHeads) {
                    val kvHead = queryHead / groups
                    val qOffset = queryHead * headWidth
                    val kvOffset = kvHead * headWidth
                    val scores = DoubleArray(position + 1)
                    var maxScore = Double.NEGATIVE_INFINITY
                    for (keyPosition in 0..position) {
                        var dot = 0.0
                        for (d in 0 until headWidth) {
                            dot += q[position][qOffset + d].toDouble() *
                                k[keyPosition][kvOffset + d].toDouble()
                        }
                        val score = dot / sqrt(headWidth.toDouble())
                        scores[keyPosition] = score
                        if (score > maxScore) maxScore = score
                    }
                    var denominator = 0.0
                    for (keyPosition in scores.indices) {
                        scores[keyPosition] = exp(scores[keyPosition] - maxScore)
                        denominator += scores[keyPosition]
                    }
                    for (keyPosition in scores.indices) {
                        val probability = scores[keyPosition] / denominator
                        for (d in 0 until headWidth) {
                            output[qOffset + d] +=
                                (probability * v[keyPosition][kvOffset + d]).toFloat()
                        }
                    }
                }
                output
            }
            hidden = Array(hidden.size) { position ->
                val projected = linear(attended[position], layer.o, width)
                FloatArray(width) { index -> hidden[position][index] + projected[index] }
            }
            hidden = Array(hidden.size) { position ->
                val normalizedFfn = rmsNorm(hidden[position], layer.ffnNorm)
                val gate = linear(normalizedFfn, layer.gate, config.feedForwardWidth)
                val up = linear(normalizedFfn, layer.up, config.feedForwardWidth)
                val activated = FloatArray(config.feedForwardWidth) { index ->
                    val value = gate[index]
                    val silu = value / (1f + exp(-value.toDouble()).toFloat())
                    silu * up[index]
                }
                val contracted = linear(activated, layer.down, width)
                FloatArray(width) { index -> hidden[position][index] + contracted[index] }
            }
        }
        return Array(hidden.size) { position ->
            linear(rmsNorm(hidden[position], finalNorm), lmHead, vocab)
        }
    }

    /** Logits for the last position, suitable for next-token sampling. */
    fun nextTokenLogits(tokens: IntArray): FloatArray = logits(tokens).last()

    /**
     * Per-request KV cache. It is intentionally not shared between prompts or callers.
     * Each layer stores already RoPE-transformed keys and raw values for prior positions.
     */
    class KvCache internal constructor(
        internal val owner: ManaModelV2,
        internal var keys: Array<FloatArray>,
        internal var values: Array<FloatArray>,
        internal val reservedBytes: Long,
        internal var nextPosition: Int = 0
    ) : AutoCloseable {
        @Volatile
        internal var closed: Boolean = false
            private set

        override fun close() {
            owner.releaseKvCache(this)
        }
    }

    // A per-model quota prevents concurrent prompts from multiplying the configured
    // KV budget without bound. A cache must be closed when its request finishes.
    private var activeKvCacheBytes: Long = 0L

    @Synchronized
    fun createKvCache(): KvCache {
        val requiredBytes = config.estimatedKvCacheBytes()
        require(requiredBytes in 1..config.maxKvCacheBytes) {
            "KV cache allocation exceeds the configured budget"
        }
        require(requiredBytes <= ManaModelV2Checkpoint.Config.MAX_KV_CACHE_BYTES) {
            "KV cache allocation exceeds the hard safety ceiling"
        }
        require(activeKvCacheBytes <= config.maxKvCacheBytes - requiredBytes) {
            "Concurrent MANA requests exceed the KV cache memory budget"
        }

        // Reserve before allocating so concurrent callers cannot race past the quota.
        activeKvCacheBytes += requiredBytes
        try {
            val kvWidth = kvHeads * headWidth
            return KvCache(
                this,
                Array(config.layerCount) { FloatArray(config.contextLength * kvWidth) },
                Array(config.layerCount) { FloatArray(config.contextLength * kvWidth) },
                requiredBytes
            )
        } catch (failure: Throwable) {
            activeKvCacheBytes -= requiredBytes
            throw failure
        }
    }

    @Synchronized
    internal fun releaseKvCache(cache: KvCache) {
        require(cache.owner === this) { "KV cache belongs to a different MANA model" }
        if (cache.closed) return
        cache.closed = true
        cache.keys = emptyArray()
        cache.values = emptyArray()
        cache.nextPosition = 0
        activeKvCacheBytes -= cache.reservedBytes
        check(activeKvCacheBytes >= 0L) { "MANA KV cache accounting underflow" }
    }

    /**
     * Incremental single-token forward pass. Position must equal cache.nextPosition;
     * callers must create a fresh cache for every independent prompt.
     */
    fun nextTokenLogits(token: Int, cache: KvCache): FloatArray {
        require(cache.owner === this) { "KV cache belongs to a different MANA model" }
        check(!cache.closed) { "KV cache is already closed" }
        require(token in 0 until vocab) { "Input contains an unknown token ID" }
        val position = cache.nextPosition
        require(position in 0 until config.contextLength) { "KV cache context is full" }

        var hidden = FloatArray(width) { column ->
            tokenEmbedding[token * width + column]
        }
        val kvWidth = kvHeads * headWidth
        for (layerIndex in layers.indices) {
            val layer = layers[layerIndex]
            val normalized = rmsNorm(hidden, layer.attentionNorm)
            val q = linear(normalized, layer.q, queryHeads * headWidth)
            val k = linear(normalized, layer.k, kvWidth)
            val v = linear(normalized, layer.v, kvWidth)
            applyRope(q, position, queryHeads)
            applyRope(k, position, kvHeads)

            val cacheOffset = position * kvWidth
            k.copyInto(cache.keys[layerIndex], cacheOffset)
            v.copyInto(cache.values[layerIndex], cacheOffset)

            val attended = FloatArray(width)
            for (queryHead in 0 until queryHeads) {
                val kvHead = queryHead / groups
                val qOffset = queryHead * headWidth
                val kvOffset = kvHead * headWidth
                val scores = DoubleArray(position + 1)
                var maxScore = Double.NEGATIVE_INFINITY
                for (keyPosition in 0..position) {
                    val keyOffset = keyPosition * kvWidth + kvOffset
                    var dot = 0.0
                    for (d in 0 until headWidth) {
                        dot += q[qOffset + d].toDouble() *
                            cache.keys[layerIndex][keyOffset + d].toDouble()
                    }
                    val score = dot / sqrt(headWidth.toDouble())
                    scores[keyPosition] = score
                    if (score > maxScore) maxScore = score
                }
                var denominator = 0.0
                for (keyPosition in scores.indices) {
                    scores[keyPosition] = exp(scores[keyPosition] - maxScore)
                    denominator += scores[keyPosition]
                }
                for (keyPosition in scores.indices) {
                    val probability = scores[keyPosition] / denominator
                    val valueOffset = keyPosition * kvWidth + kvOffset
                    for (d in 0 until headWidth) {
                        attended[qOffset + d] +=
                            (probability * cache.values[layerIndex][valueOffset + d]).toFloat()
                    }
                }
            }

            val projected = linear(attended, layer.o, width)
            hidden = FloatArray(width) { index -> hidden[index] + projected[index] }
            val normalizedFfn = rmsNorm(hidden, layer.ffnNorm)
            val gate = linear(normalizedFfn, layer.gate, config.feedForwardWidth)
            val up = linear(normalizedFfn, layer.up, config.feedForwardWidth)
            val activated = FloatArray(config.feedForwardWidth) { index ->
                val value = gate[index]
                val silu = value / (1f + exp(-value.toDouble()).toFloat())
                silu * up[index]
            }
            val contracted = linear(activated, layer.down, width)
            hidden = FloatArray(width) { index -> hidden[index] + contracted[index] }
        }
        cache.nextPosition++
        return linear(rmsNorm(hidden, finalNorm), lmHead, vocab)
    }

    /** Local BPE-tokenized generation. No network or external model is used. */
    fun generateText(
        prompt: String,
        tokenizer: ManaBPETokenizer,
        maxNewTokens: Int = 64,
        temperature: Float = 0.8f,
        topK: Int = 20,
        seed: Long = 1L
    ): String {
        require(tokenizer.vocabularySize == vocab) {
            "Tokenizer vocabulary does not match model vocabulary"
        }
        require(maxNewTokens in 0..4096) { "Invalid generation length" }
        require(temperature.isFinite() && temperature > 0f) {
            "Temperature must be finite and positive"
        }
        require(topK in 0..vocab) { "topK is outside the vocabulary" }
        val encoded = tokenizer.encode(prompt, addBos = true)
        val promptTokens = if (encoded.size > config.contextLength) {
            encoded.takeLast(config.contextLength).toIntArray()
        } else {
            encoded
        }
        val generated = ArrayList<Int>()
        val random = Random(seed)
        var cache = createKvCache()
        try {
        val sequence = promptTokens.toMutableList()
        var scores = FloatArray(vocab)
        for (token in promptTokens) {
            scores = nextTokenLogits(token, cache)
        }
        repeat(maxNewTokens) {
            scores[ManaBPETokenizer.PAD] = Float.NEGATIVE_INFINITY
            scores[ManaBPETokenizer.BOS] = Float.NEGATIVE_INFINITY
            scores[ManaBPETokenizer.UNK] = Float.NEGATIVE_INFINITY
            val candidates = scores.indices.filter { scores[it].isFinite() }
                .sortedByDescending { scores[it] }
                .let { sorted -> if (topK > 0) sorted.take(topK) else sorted }
            require(candidates.isNotEmpty()) { "No valid token candidates" }
            val maxScore = scores[candidates.first()] / temperature
            val weights = DoubleArray(candidates.size) { index ->
                exp((scores[candidates[index]] / temperature - maxScore).toDouble())
            }
            val total = weights.sum()
            var choice = random.nextDouble() * total
            var selected = candidates.last()
            for (index in candidates.indices) {
                choice -= weights[index]
                if (choice <= 0.0) {
                    selected = candidates[index]
                    break
                }
            }
            if (selected == ManaBPETokenizer.EOS) return tokenizer.decode(generated.toIntArray())
            generated.add(selected)
            sequence.add(selected)
            if (generated.size < maxNewTokens) {
                if (cache.nextPosition < config.contextLength) {
                    scores = nextTokenLogits(selected, cache)
                } else {
                    // Re-prefill a sliding context window when the cache reaches its limit.
                    cache.close()
                    cache = createKvCache()
                    for (token in sequence.takeLast(config.contextLength)) {
                        scores = nextTokenLogits(token, cache)
                    }
                }
            }
        }
        return tokenizer.decode(generated.toIntArray())
        } finally {
            cache.close()
        }
    }

    private fun rmsNorm(input: FloatArray, weight: FloatArray): FloatArray {
        var sumSquares = 0.0
        for (value in input) sumSquares += value.toDouble() * value.toDouble()
        val meanSquare = (sumSquares / input.size).toFloat()
        val scale = 1f / sqrt(meanSquare + 1e-6f)
        return FloatArray(input.size) { index -> (input[index] * scale) * weight[index] }
    }

    /** Weight layout follows PyTorch Linear: [out_features, in_features], no bias. */
    private fun linear(input: FloatArray, weight: FloatArray, outputSize: Int): FloatArray {
        require(weight.size == outputSize * input.size)
        return FloatArray(outputSize) { row ->
            var sum = 0.0
            val offset = row * input.size
            for (column in input.indices) {
                sum += weight[offset + column].toDouble() * input[column].toDouble()
            }
            sum.toFloat()
        }
    }

    private fun applyRope(values: FloatArray, position: Int, heads: Int) {
        for (head in 0 until heads) {
            val base = head * headWidth
            for (pair in 0 until headWidth / 2) {
                val evenIndex = base + pair * 2
                val oddIndex = evenIndex + 1
                val inverseFrequency = 1.0 / Math.pow(10000.0, (2.0 * pair) / headWidth)
                val angle = position * inverseFrequency
                val cosine = kotlin.math.cos(angle).toFloat()
                val sine = kotlin.math.sin(angle).toFloat()
                val even = values[evenIndex]
                val odd = values[oddIndex]
                values[evenIndex] = even * cosine - odd * sine
                values[oddIndex] = even * sine + odd * cosine
            }
        }
    }
}
