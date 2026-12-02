package com.mana.rebuild.core.engine

import java.io.InputStream

/**
 * Local-only owner of the active MANA model.
 *
 * Loading is transactional: a candidate checkpoint is fully validated and its model
 * constructed before it replaces the currently active model. No network or storage
 * access is performed here; the Android host supplies an app-private InputStream.
 */
class ManaBrainEngine {
    sealed interface LoadResult {
        data class Loaded(val config: ManaModelCheckpoint.Config) : LoadResult
        data class Rejected(val reason: String) : LoadResult
    }

    @Volatile
    private var activeModel: ManaMicroModel? = null

    @Volatile
    private var activeConfig: ManaModelCheckpoint.Config? = null

    val isReady: Boolean get() = activeModel != null
    val config: ManaModelCheckpoint.Config? get() = activeConfig

    @Synchronized
    fun load(checkpointStream: InputStream): LoadResult {
        return try {
            val checkpoint = ManaModelCheckpoint.read(checkpointStream)
            val candidate = ManaMicroModel(checkpoint)
            activeModel = candidate
            activeConfig = checkpoint.config
            LoadResult.Loaded(checkpoint.config)
        } catch (error: Exception) {
            LoadResult.Rejected(error.message ?: "Checkpoint rejected")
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
        val model = activeModel ?: throw IllegalStateException("MANA Brain model is not loaded")
        return model.generateText(prompt, maxNewTokens, temperature, topK, seed)
    }

    @Synchronized
    fun unload() {
        activeModel = null
        activeConfig = null
    }
}
