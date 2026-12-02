package com.mana.rebuild.core.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.tanh
import java.util.Random

/**
 * Native Float32 CPU inference for MANA's experimental decoder-only Transformer v1.
 * It consumes only a validated MANAMDL1 checkpoint and has no network or file access.
 */
class ManaMicroModel(private val checkpoint: ManaModelCheckpoint) {
    private val width = checkpoint.config.modelWidth
    private val heads = checkpoint.config.attentionHeads
    private val headWidth = width / heads
    private val vocabulary = checkpoint.config.vocabularySize
    private val context = checkpoint.config.contextLength

    private val tokEmb = checkpoint.tensor("tok_emb.weight")
    private val posEmb = checkpoint.tensor("pos_emb.weight")
    private val blocks = (0 until checkpoint.config.layerCount).map { index ->
        val p = "blocks.$index."
        BlockWeights(
            ln1Weight = checkpoint.tensor(p + "ln1.weight"),
            ln1Bias = checkpoint.tensor(p + "ln1.bias"),
            qkvWeight = checkpoint.tensor(p + "attn.qkv.weight"),
            qkvBias = checkpoint.tensor(p + "attn.qkv.bias"),
            projWeight = checkpoint.tensor(p + "attn.proj.weight"),
            projBias = checkpoint.tensor(p + "attn.proj.bias"),
            ln2Weight = checkpoint.tensor(p + "ln2.weight"),
            ln2Bias = checkpoint.tensor(p + "ln2.bias"),
            fc1Weight = checkpoint.tensor(p + "fc1.weight"),
            fc1Bias = checkpoint.tensor(p + "fc1.bias"),
            fc2Weight = checkpoint.tensor(p + "fc2.weight"),
            fc2Bias = checkpoint.tensor(p + "fc2.bias")
        )
    }
    private val finalNormWeight = checkpoint.tensor("ln_f.weight")
    private val finalNormBias = checkpoint.tensor("ln_f.bias")
    private val outputWeight = checkpoint.tensor("lm_head.weight")

    private data class BlockWeights(
        val ln1Weight: FloatArray,
        val ln1Bias: FloatArray,
        val qkvWeight: FloatArray,
        val qkvBias: FloatArray,
        val projWeight: FloatArray,
        val projBias: FloatArray,
        val ln2Weight: FloatArray,
        val ln2Bias: FloatArray,
        val fc1Weight: FloatArray,
        val fc1Bias: FloatArray,
        val fc2Weight: FloatArray,
        val fc2Bias: FloatArray
    )

    init {
        require(width % heads == 0) { "Model width must be divisible by attention heads" }
    }

    /** Returns the next-token logits for the final position in the supplied token sequence. */
    fun logits(tokens: IntArray): FloatArray {
        require(tokens.isNotEmpty()) { "At least one input token is required" }
        require(tokens.size <= context) { "Input exceeds model context length" }
        require(tokens.all { it in 0 until vocabulary }) { "Input contains an unknown token ID" }

        val length = tokens.size
        var hidden = Array(length) { position ->
            val tokenOffset = tokens[position] * width
            val positionOffset = position * width
            FloatArray(width) { column ->
                tokEmb[tokenOffset + column] + posEmb[positionOffset + column]
            }
        }

        for (block in blocks) {
            val normalized = Array(length) { row ->
                layerNorm(hidden[row], block.ln1Weight, block.ln1Bias)
            }
            val qkv = Array(length) { row ->
                linear(normalized[row], block.qkvWeight, block.qkvBias, width * 3)
            }
            val attended = Array(length) { FloatArray(width) }
            for (position in 0 until length) {
                for (head in 0 until heads) {
                    val headOffset = head * headWidth
                    val scores = DoubleArray(position + 1)
                    var maxScore = Double.NEGATIVE_INFINITY
                    for (keyPosition in 0..position) {
                        var dot = 0.0
                        for (d in 0 until headWidth) {
                            dot += qkv[position][headOffset + d].toDouble() *
                                qkv[keyPosition][width + headOffset + d].toDouble()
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
                            attended[position][headOffset + d] +=
                                (probability * qkv[keyPosition][width * 2 + headOffset + d]).toFloat()
                        }
                    }
                }
            }

            hidden = Array(length) { position ->
                val projected = linear(attended[position], block.projWeight, block.projBias, width)
                FloatArray(width) { i -> hidden[position][i] + projected[i] }
            }
            hidden = Array(length) { position ->
                val normalizedSecond = layerNorm(hidden[position], block.ln2Weight, block.ln2Bias)
                val expanded = linear(normalizedSecond, block.fc1Weight, block.fc1Bias, checkpoint.config.feedForwardWidth)
                val activated = FloatArray(expanded.size) { i -> geluTanh(expanded[i]) }
                val contracted = linear(activated, block.fc2Weight, block.fc2Bias, width)
                FloatArray(width) { i -> hidden[position][i] + contracted[i] }
            }
        }

        val finalHidden = layerNorm(hidden.last(), finalNormWeight, finalNormBias)
        return linear(finalHidden, outputWeight, FloatArray(vocabulary), vocabulary)
    }

    /**
     * Greedy/top-k sampling. The returned array contains the prompt followed by generated tokens.
     * PAD, BOS and UNK are suppressed during generation; EOS ends generation.
     */
    fun generate(
        promptTokens: IntArray,
        maxNewTokens: Int,
        temperature: Float = 1f,
        topK: Int = 0,
        seed: Long = 1L
    ): IntArray {
        require(promptTokens.isNotEmpty()) { "Prompt must contain at least one token" }
        require(maxNewTokens in 0..4096) { "Invalid generation length" }
        require(temperature.isFinite() && temperature > 0f) { "Temperature must be finite and positive" }
        require(topK in 0..vocabulary) { "topK is outside the vocabulary" }
        require(promptTokens.all { it in 0 until vocabulary }) { "Prompt contains an unknown token ID" }

        val result = promptTokens.toMutableList()
        val random = Random(seed)
        repeat(maxNewTokens) {
            val window = result.takeLast(context).toIntArray()
            val nextLogits = logits(window)
            nextLogits[ManaTokenizer.PAD] = Float.NEGATIVE_INFINITY
            nextLogits[ManaTokenizer.BOS] = Float.NEGATIVE_INFINITY
            nextLogits[ManaTokenizer.UNK] = Float.NEGATIVE_INFINITY
            val next = sample(nextLogits, temperature, topK, random)
            result += next
            if (next == ManaTokenizer.EOS) return result.toIntArray()
        }
        return result.toIntArray()
    }

    fun generateText(
        prompt: String,
        maxNewTokens: Int = 64,
        temperature: Float = 0.8f,
        topK: Int = 20,
        seed: Long = 1L
    ): String {
        val tokenizer = ManaTokenizer()
        val encoded = tokenizer.encode(prompt, addBos = true)
        val boundedPrompt = if (encoded.size > context) encoded.takeLast(context).toIntArray() else encoded
        val generated = generate(boundedPrompt, maxNewTokens, temperature, topK, seed)
        return tokenizer.decode(generated.copyOfRange(boundedPrompt.size, generated.size))
    }

    private fun sample(logits: FloatArray, temperature: Float, topK: Int, random: Random): Int {
        val candidates = logits.indices.filter { logits[it].isFinite() }
            .sortedByDescending { logits[it] }
            .let { sorted -> if (topK > 0) sorted.take(topK) else sorted }
        require(candidates.isNotEmpty()) { "No valid token candidates" }
        val maxLogit = logits[candidates.first()] / temperature
        val weights = DoubleArray(candidates.size) { index ->
            exp((logits[candidates[index]] / temperature - maxLogit).toDouble())
        }
        val total = weights.sum()
        var choice = random.nextDouble() * total
        for (index in candidates.indices) {
            choice -= weights[index]
            if (choice <= 0.0) return candidates[index]
        }
        return candidates.last()
    }

    private fun layerNorm(input: FloatArray, weight: FloatArray, bias: FloatArray): FloatArray {
        var mean = 0.0
        for (value in input) mean += value.toDouble()
        mean /= input.size
        var variance = 0.0
        for (value in input) {
            val delta = value.toDouble() - mean
            variance += delta * delta
        }
        variance /= input.size
        val inverseStd = 1.0 / sqrt(variance + 1e-5)
        return FloatArray(input.size) { index ->
            (((input[index].toDouble() - mean) * inverseStd).toFloat() * weight[index]) + bias[index]
        }
    }

    private fun linear(input: FloatArray, weight: FloatArray, bias: FloatArray, outputSize: Int): FloatArray {
        val inputSize = input.size
        require(weight.size == outputSize * inputSize && bias.size == outputSize)
        return FloatArray(outputSize) { row ->
            var sum = bias[row].toDouble()
            val offset = row * inputSize
            for (column in 0 until inputSize) {
                sum += weight[offset + column].toDouble() * input[column].toDouble()
            }
            sum.toFloat()
        }
    }

    /** Matches PyTorch GELU(approximate="tanh") used by the training graph. */
    private fun geluTanh(value: Float): Float {
        val x = value.toDouble()
        val inner = sqrt(2.0 / Math.PI) * (x + 0.044715 * x * x * x)
        return (0.5 * x * (1.0 + tanh(inner))).toFloat()
    }
}
