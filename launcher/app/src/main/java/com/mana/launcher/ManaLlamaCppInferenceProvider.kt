package com.mana.launcher

import android.content.Context
import com.mana.brain.InferenceProvider
import com.mana.os.core.JniManaLlamaCppRuntime
import com.mana.os.core.ManaLlamaCppConnector
import com.mana.os.core.ManaLlamaCppRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Local-only inference adapter for an owner-imported GGUF model.
 * The native runtime is loaded lazily; no weights are downloaded or bundled.
 */
class ManaLlamaCppInferenceProvider(
    context: Context,
    private val modelStore: ManaGgufModelStore = ManaGgufModelStore(context),
    private val resourceCheck: (Context, File) -> Boolean = { app, file ->
        ManaResourceGovernor.canLoadModel(app, file)
    }
) : InferenceProvider, AutoCloseable {
    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile private var nativeRuntime: ManaLlamaCppRuntime? = null
    private var connector: ManaLlamaCppConnector? = null
    private var activeModelKey: String? = null

    override val id: String = "mana-llama-cpp-local"

    override fun isAvailable(): Boolean {
        val model = modelStore.activeModel() ?: return false
        if (!resourceCheck(appContext, model.file)) return false
        return runCatching {
            synchronized(lock) { runtimeLocked() }
        }.isSuccess
    }

    override suspend fun generate(prompt: String): String = withContext(Dispatchers.IO) {
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS) {
            "MANA local prompt is empty or exceeds the safe limit."
        }
        val model = modelStore.activeModel() ?: error("No owner-imported GGUF model is active.")
        require(resourceCheck(appContext, model.file)) {
            "Insufficient available RAM for the selected GGUF model. MANA Core remains available."
        }

        val engine = synchronized(lock) {
            val modelKey = model.file.absolutePath + ":" + model.sha256
            if (connector == null || activeModelKey != modelKey) {
                connector?.close()
                val verified = modelStore.verifyActiveModel()
                    ?: error("GGUF SHA-256 verification failed; the native model was not loaded.")
                require(verified.sha256 == model.sha256) {
                    "Active GGUF metadata changed during model activation; retry the request."
                }
                connector = ManaLlamaCppConnector(
                    modelFile = verified.file,
                    runtime = runtimeLocked(),
                    contextSize = CONTEXT_SIZE,
                    threads = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_THREADS),
                    maxTokens = MAX_OUTPUT_TOKENS,
                    temperature = 0.7f
                )
                activeModelKey = modelKey
            }
            checkNotNull(connector)
        }

        val inferencePrompt = when {
            model.sha256.equals(ManaGgufModelStore.RECOMMENDED_MODEL_SHA256, ignoreCase = true) ->
                ManaQwen3ChatTemplate.format(prompt)
            model.sha256.equals(ManaGgufModelStore.GEMMA3_MODEL_SHA256, ignoreCase = true) ->
                ManaGemma3ChatTemplate.format(prompt)
            else -> prompt
        }
        val envelope = buildString {
            append("MANA-REASONING/1\n")
            append("sensitive=false\n")
            append("prompt-length=")
            append(inferencePrompt.length)
            append('\n')
            append(inferencePrompt)
        }
        engine.execute("chat.respond", envelope)
    }

    override fun close() {
        synchronized(lock) {
            runCatching { connector?.close() }
            connector = null
            activeModelKey = null
            nativeRuntime = null
        }
    }

    private fun runtimeLocked(): ManaLlamaCppRuntime {
        nativeRuntime?.let { return it }
        return JniManaLlamaCppRuntime().also { nativeRuntime = it }
    }

    companion object {
        private const val CONTEXT_SIZE = 2_048
        private const val MAX_THREADS = 4
        private const val MAX_OUTPUT_TOKENS = 256
        private const val MAX_PROMPT_CHARS = 31_900
    }
}
