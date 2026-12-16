package com.mana.gamebrain

import android.util.Log
import com.mana.os.core.JniManaLlamaCppRuntime
import com.mana.brain.BrainRequest
import com.mana.brain.InferenceProvider
import com.mana.brain.ManaBrain
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Project-owned execution/orchestration core; WorldMind supplies the game-specific cognitive profile. */
class MonoEngine(private val memoryFile: File) : AutoCloseable {
    data class Turn(val text: String, val worldAction: String?)

    private interface LocalBackend : AutoCloseable {
        fun load(file: File)
        fun ready(): Boolean
        fun name(): String
        suspend fun generate(prompt: String, onChunk: (String) -> Unit): String
    }

    private class LlamaCppBackend : LocalBackend {
        private var runtime: JniManaLlamaCppRuntime? = null
        private var modelHandle: Long? = null
        private var activeName = ""

        override fun load(file: File) {
            close()
            require(file.extension.equals("gguf", ignoreCase = true)) {
                "MANA offline runtime requires a GGUF model."
            }
            val candidate = JniManaLlamaCppRuntime()
            val threads = Runtime.getRuntime().availableProcessors().coerceAtLeast(1).coerceAtMost(6)
            val handle = candidate.loadModel(file.absolutePath, 8_192, threads)
            check(handle != 0L) { "llama.cpp could not load the GGUF model." }
            runtime = candidate
            modelHandle = handle
            activeName = "${file.name} · llama.cpp CPU"
        }

        override fun ready() = runtime != null && modelHandle != null
        override fun name() = activeName

        override suspend fun generate(prompt: String, onChunk: (String) -> Unit): String {
            val activeRuntime = runtime ?: error("Local MANA runtime is not loaded")
            val handle = modelHandle ?: error("Local MANA GGUF model is not loaded")
            val budget = (24_000 - WorldMind.SYSTEM_INSTRUCTION.length - 1_024).coerceAtLeast(2_048)
            val chatPrompt = buildString {
                append("<|im_start|>system\\n")
                append(WorldMind.SYSTEM_INSTRUCTION)
                append("<|im_end|>\\n<|im_start|>user\\n")
                append(prompt.takeLast(budget))
                append("<|im_end|>\\n<|im_start|>assistant\\n")
            }
            val answer = activeRuntime.generate(handle, chatPrompt, 512, 0.72f)
            if (answer.isNotBlank()) onChunk(answer)
            return answer
        }

        override fun close() {
            val handle = modelHandle
            if (handle != null) runCatching { runtime?.releaseModel(handle) }
            modelHandle = null
            runtime = null
            activeName = ""
        }
    }

    private val stopped = AtomicBoolean(false)
    private val backend: LocalBackend = LlamaCppBackend()
    private val worldMind = WorldMind(memoryFile)
    private val allowedActions = setOf(
        "follow_player", "explore", "rest", "gather", "build_house",
        "create_tree", "create_rock", "create_crystal",
        "spawn_deer", "spawn_rabbit", "spawn_villager"
    )

    @Synchronized fun loadModel(file: File) {
        check(!stopped.get()) { "MonoEngine is stopped" }
        require(file.isFile && file.canRead() && file.length() > 1024L * 1024L && file.extension.equals("gguf", ignoreCase = true)) {
            "Local model file is missing, unreadable or too small"
        }
        backend.load(file.canonicalFile)
    }

    fun isReady() = !stopped.get() && backend.ready()
    fun modelName() = backend.name()

    @Synchronized fun respond(message: String, worldState: String, onChunk: (String) -> Unit): Turn {
        check(isReady()) { "Load a local model before chatting" }
        val clean = message.trim()
        require(clean.isNotEmpty() && clean.length <= 8_000) { "Message is empty or too long" }
        val prompt = worldMind.buildPrompt(worldState, clean)
        val localProvider = object : InferenceProvider {
            override val id: String = "mana-game-local"
            override fun isAvailable(): Boolean = backend.ready()
            override suspend fun generate(providerPrompt: String): String =
                backend.generate(providerPrompt, onChunk)
        }
        // The shared MANA Brain remains the reasoning router. No cloud provider is
        // registered here: world perception and memory stay local by default.
        val raw = runBlocking {
            ManaBrain(localProvider = localProvider, cloudProviders = emptyList()).respond(
                BrainRequest(prompt = prompt, allowCloud = false, sensitive = true)
            ).text
        }
        val match = ACTION_PATTERN.find(raw)
        val action = match?.groupValues?.getOrNull(1)?.let { encoded ->
            runCatching {
                val json = JSONObject(encoded)
                require(json.length() == 1) { "Unsupported action fields" }
                require(json.optString("type") in allowedActions) { "Unregistered world action" }
                json.toString()
            }.onFailure { Log.w(TAG, "WorldMind rejected a world action", it) }.getOrNull()
        }
        val answer = ACTION_PATTERN.replace(raw, "").trim()
        worldMind.remember(clean, answer, action)
        return Turn(answer, action)
    }

    @Synchronized override fun close() {
        if (stopped.compareAndSet(false, true)) backend.close()
    }

    companion object {
        private const val TAG = "MonoEngine"
        private val ACTION_PATTERN = Regex(
            """\[\[MANA_ACTION:(\{.*?\})\]\]""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
    }
}
