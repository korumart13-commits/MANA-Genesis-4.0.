package com.mana.gamebrain

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.mana.brain.BrainRequest
import com.mana.brain.InferenceProvider
import com.mana.brain.ManaBrain
import kotlinx.coroutines.flow.collect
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

    private class LiteRtBackend : LocalBackend {
        private var engine: Engine? = null
        private var conversation: Conversation? = null
        private var activeName = ""

        override fun load(file: File) {
            close()
            var candidate: Engine? = null
            try {
                candidate = Engine(EngineConfig(
                    modelPath = file.absolutePath,
                    backend = Backend.GPU(),
                    cacheDir = File(file.parentFile, "cache").absolutePath
                ))
                candidate.initialize()
            } catch (gpuError: Exception) {
                Log.w(TAG, "GPU unavailable; retrying on CPU", gpuError)
                runCatching { candidate?.close() }
                candidate = createCpuEngine(file)
            } catch (gpuError: LinkageError) {
                Log.w(TAG, "GPU runtime unavailable; retrying on CPU", gpuError)
                runCatching { candidate?.close() }
                candidate = createCpuEngine(file)
            }
            val readyEngine = requireNotNull(candidate)
            try {
                val session = readyEngine.createConversation(ConversationConfig(
                    systemInstruction = Contents.of(WorldMind.SYSTEM_INSTRUCTION),
                    samplerConfig = SamplerConfig(topK = 40, topP = 0.92, temperature = 0.72)
                ))
                engine = readyEngine
                conversation = session
                activeName = file.name
            } catch (error: Exception) {
                runCatching { readyEngine.close() }
                throw error
            }
        }

        private fun createCpuEngine(file: File): Engine =
            Engine(EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)),
                cacheDir = File(file.parentFile, "cache").absolutePath
            )).also { it.initialize() }

        override fun ready() = conversation != null
        override fun name() = activeName

        override suspend fun generate(prompt: String, onChunk: (String) -> Unit): String {
            val session = conversation ?: error("Local model is not loaded")
            val result = StringBuilder()
            session.sendMessageAsync(prompt).collect { chunk ->
                val part = chunk.toString()
                result.append(part)
                onChunk(part)
            }
            return result.toString()
        }

        override fun close() {
            runCatching { conversation?.close() }
            conversation = null
            runCatching { engine?.close() }
            engine = null
            activeName = ""
        }
    }

    private val stopped = AtomicBoolean(false)
    private val backend: LocalBackend = LiteRtBackend()
    private val worldMind = WorldMind(memoryFile)
    private val allowedActions = setOf(
        "follow_player", "explore", "rest", "gather", "build_house",
        "create_tree", "create_rock", "create_crystal",
        "spawn_deer", "spawn_rabbit", "spawn_villager"
    )

    @Synchronized fun loadModel(file: File) {
        check(!stopped.get()) { "MonoEngine is stopped" }
        require(file.isFile && file.canRead() && file.length() > 1024L * 1024L) {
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
