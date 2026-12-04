package com.mana.launcher

import android.content.Context
import com.mana.brain.InferenceProvider
import com.mana.os.core.JniManaLlamaCppRuntime
import com.mana.os.core.ManaLlamaCppConnector
import com.mana.os.core.ManaLlamaCppRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Local-only inference adapter for the bundled, checksum-pinned Qwen3 GGUF model.
 * Model activation and native initialization are deferred until the first owner prompt.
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
    private val inferenceMutex = Mutex()

    @Volatile private var nativeRuntime: ManaLlamaCppRuntime? = null
    private var connector: ManaLlamaCppConnector? = null
    private var activeModelKey: String? = null

    override val id: String = "mana-llama-cpp-local"

    override fun isAvailable(): Boolean {
        val model = modelStore.activeModel()
        if (model != null) return runCatching { resourceCheck(appContext, model.file) }.getOrDefault(false)
        val bundledBytes = modelStore.bundledQwen3SizeBytes() ?: return false
        return runCatching {
            ManaResourceGovernor.canLoadModelBytes(appContext, bundledBytes)
        }.getOrDefault(false)
    }

    override suspend fun generate(prompt: String): String = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS) {
                "MANA local prompt is empty or exceeds the safe limit."
            }

            // Do not copy a 1.3 GB model or initialize JNI during app startup.
            // Activate the embedded, checksum-pinned asset only after a real user request.
            val model = modelStore.activeModel() ?: run {
                val bundledBytes = modelStore.bundledQwen3SizeBytes()
                    ?: error("The bundled Qwen3 asset is missing from this APK.")
                require(ManaResourceGovernor.canLoadModelBytes(appContext, bundledBytes)) {
                    "Not enough available RAM for Qwen3 right now. MANA Core remains available."
                }
                modelStore.installBundledQwen3()
            }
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
                        temperature = 0.65f
                    )
                    activeModelKey = modelKey
                }
                checkNotNull(connector)
            }

            val inferencePrompt = if (
                model.sha256.equals(ManaGgufModelStore.RECOMMENDED_MODEL_SHA256, ignoreCase = true)
            ) ManaQwen3ChatTemplate.format(prompt) else prompt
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
        // SM6225 exposes multiple CPU cores. Four inference threads improve token throughput
        // without trying to occupy every efficiency/performance core or starving Android UI.
        private const val CONTEXT_SIZE = 3_072
        private const val MAX_THREADS = 4
        private const val MAX_OUTPUT_TOKENS = 256
        private const val MAX_PROMPT_CHARS = 31_900
    }
}
