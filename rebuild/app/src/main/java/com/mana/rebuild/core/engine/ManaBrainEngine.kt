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

    private data class ActiveModel(
        val model: ManaMicroModel,
        val config: ManaModelCheckpoint.Config
    )

    @Volatile
    private var active: ActiveModel? = null

    val isReady: Boolean get() = active != null
    val config: ManaModelCheckpoint.Config? get() = active?.config

    @Synchronized
    fun load(checkpointStream: InputStream): LoadResult {
        return try {
            val checkpoint = ManaModelCheckpoint.read(checkpointStream)
            val candidate = ActiveModel(ManaMicroModel(checkpoint), checkpoint.config)
            active = candidate
            LoadResult.Loaded(candidate.config)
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
        val snapshot = active ?: throw IllegalStateException("MANA Brain model is not loaded")
        return snapshot.model.generateText(prompt, maxNewTokens, temperature, topK, seed)
    }

    @Synchronized
    fun unload() {
        active = null
    }
}
