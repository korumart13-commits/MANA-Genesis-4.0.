package com.mana.rebuild.core.engine

import java.io.InputStream

/**
 * Local-only owner of the active MANA model.
 *
 * V1 and v2 are loaded as isolated candidates. A failed parse, tokenizer hash check,
 * or model construction never replaces the currently active runtime.
 */
class ManaBrainEngine {
    sealed interface LoadResult {
        data class Loaded(val config: ManaModelCheckpoint.Config) : LoadResult
        data class Rejected(val reason: String) : LoadResult
    }

    sealed interface V2LoadResult {
        data class Loaded(
            val config: ManaModelV2Checkpoint.Config,
            val tokenizerSha256: String
        ) : V2LoadResult
        data class Rejected(val reason: String) : V2LoadResult
    }

    private sealed interface ActiveRuntime {
        val version: Int
        val contextLength: Int
        fun generateText(
            prompt: String,
            maxNewTokens: Int,
            temperature: Float,
            topK: Int,
            seed: Long
        ): String
    }

    private data class V1Runtime(
        val model: ManaMicroModel,
        val modelConfig: ManaModelCheckpoint.Config
    ) : ActiveRuntime {
        override val version: Int = 1
        override val contextLength: Int get() = modelConfig.contextLength
        override fun generateText(
            prompt: String, maxNewTokens: Int, temperature: Float, topK: Int, seed: Long
        ): String = model.generateText(prompt, maxNewTokens, temperature, topK, seed)
    }

    private data class V2Runtime(
        val model: ManaModelV2,
        val tokenizer: ManaBPETokenizer,
        val modelConfig: ManaModelV2Checkpoint.Config
    ) : ActiveRuntime {
        override val version: Int = 2
        override val contextLength: Int get() = modelConfig.contextLength
        override fun generateText(
            prompt: String, maxNewTokens: Int, temperature: Float, topK: Int, seed: Long
        ): String = model.generateText(prompt, tokenizer, maxNewTokens, temperature, topK, seed)
    }

    @Volatile
    private var active: ActiveRuntime? = null

    val isReady: Boolean get() = active != null
    val modelVersion: Int? get() = active?.version
    val contextLength: Int? get() = active?.contextLength
    val config: ManaModelCheckpoint.Config?
        get() = (active as? V1Runtime)?.modelConfig
    val v2Config: ManaModelV2Checkpoint.Config?
        get() = (active as? V2Runtime)?.modelConfig

    @Synchronized
    fun load(checkpointStream: InputStream): LoadResult {
        return try {
            val checkpoint = ManaModelCheckpoint.read(checkpointStream)
            val candidate = V1Runtime(ManaMicroModel(checkpoint), checkpoint.config)
            active = candidate
            LoadResult.Loaded(candidate.modelConfig)
        } catch (error: Exception) {
            LoadResult.Rejected(error.message ?: "Checkpoint rejected")
        }
    }

    /** Loads tokenizer and MANAMDL2 as one candidate, bound by the tokenizer's SHA-256. */
    @Synchronized
    fun loadV2(
        checkpointStream: InputStream,
        tokenizerStream: InputStream
    ): V2LoadResult {
        return try {
            val tokenizer = ManaBPETokenizer.read(tokenizerStream)
            val checkpoint = ManaModelV2Checkpoint.read(checkpointStream, tokenizer.sha256)
            val candidate = V2Runtime(
                ManaModelV2(checkpoint), tokenizer, checkpoint.config
            )
            active = candidate
            V2LoadResult.Loaded(candidate.modelConfig, tokenizer.sha256)
        } catch (error: Exception) {
            V2LoadResult.Rejected(error.message ?: "MANA v2 checkpoint rejected")
        }
    }

    /** Runs local inference using the current immutable model snapshot. */
    fun generateText(
        prompt: String,
        maxNewTokens: Int = 64,
        temperature: Float = 0.8f,
        topK: Int = 20,
        seed: Long = 1L
    ): String {
        val snapshot = active ?: throw IllegalStateException("MANA Brain model is not loaded")
        return snapshot.generateText(prompt, maxNewTokens, temperature, topK, seed)
    }

    @Synchronized
    fun unload() {
        active = null
    }
}
