package com.mana.launcher

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.SamplerConfig
import com.mana.os.core.JniManaLlamaCppRuntime
import com.mana.os.core.ManaLlamaCppRuntime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** Owns LiteRT-LM and llama.cpp model backends on one dedicated background thread. */
class LocalModelRuntime(context: Context, private val cacheDirectory: File) : LocalInferenceRuntime {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "MANA-Local-Inference") }
    private val closed = AtomicBoolean(false)
    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null
    @Volatile private var loadedModel: File? = null
    @Volatile private var loadedBackend: String? = null
    @Volatile private var llamaRuntime: ManaLlamaCppRuntime? = null
    @Volatile private var llamaModelHandle: Long? = null
    private val llamaHistory = mutableListOf<Pair<String, String>>()
    private val activeJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    private val nextNativeRequestId = java.util.concurrent.atomic.AtomicLong(0L)
    private val activeNativeCancellation = java.util.concurrent.atomic.AtomicReference<LocalInferenceCancellation?>(null)


    override fun isReady(): Boolean = (conversation != null || llamaModelHandle != null) && loadedModel?.isFile == true
    override fun modelName(): String? = loadedModel?.let { "${it.name} · ${loadedBackend ?: "unknown"}" }

    override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<String>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }
        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA local inference runtime is shut down")))
            return
        }
        try {
            executor.execute {
                try {
                    require(modelFile.isFile && modelFile.canRead() && modelFile.length() > 0L) { "Файл модели недоступен или пуст." }
                    val format = modelFile.extension.lowercase()
                    require(format == "litertlm" || format == "gguf") {
                        "Поддерживаются только .gguf (llama.cpp) и .litertlm (LiteRT-LM)."
                    }
                    closeLoaded()
                    cacheDirectory.mkdirs()
                    if (format == "gguf") {
                        // Portable CPU-first ARM64 path. GPU offload remains disabled until
                        // it is benchmarked and validated on the exact RMX5566RU device.
                        val native = JniManaLlamaCppRuntime()
                        val threads = ManaInferencePerformancePolicy.selectCpuThreads(appContext, Runtime.getRuntime().availableProcessors())
                        val handle = native.loadModel(modelFile.absolutePath, 4_096, threads)
                        check(handle != 0L) { "llama.cpp did not return a valid model handle." }
                        llamaRuntime = native
                        llamaModelHandle = handle
                        loadedModel = modelFile
                        loadedBackend = "llama.cpp CPU · context 4096 · adaptive $threads threads"
                    } else {
                        val (candidate, newConversation, backendName) = createEngineWithFallback(modelFile)
                        engine = candidate
                        conversation = newConversation
                        loadedModel = modelFile
                        loadedBackend = "LiteRT-LM · $backendName"
                    }
                    complete(Result.success("${modelFile.name} · ${loadedBackend}"))
                } catch (error: Exception) {
                    closeLoaded()
                    complete(Result.failure(error))
                }
            }
        } catch (rejected: RejectedExecutionException) {
            complete(Result.failure(IllegalStateException("MANA local inference runtime is shutting down", rejected)))
        }
    }

    override fun generate(prompt: String, onChunk: (String) -> Unit, callback: (Result<Unit>) -> Unit): LocalInferenceCancellation {
        val cancellation = LocalInferenceCancellation()
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }
        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA local inference runtime is shut down")))
            cancellation.cancel()
            return cancellation
        }
        try {
            executor.execute {
                if (cancellation.isCancelled()) {
                    complete(Result.failure(CancellationException("MANA inference request cancelled")))
                    return@execute
                }
                try {
                    require(prompt.isNotBlank()) { "Пустой запрос." }
                    val native = llamaRuntime
                    val nativeHandle = llamaModelHandle
                    if (native != null && nativeHandle != null) {
                        val requestPrompt = buildLlamaPrompt(prompt)
                        val requestId = nextNativeRequestId.incrementAndGet().coerceAtLeast(1L)
                        activeNativeCancellation.set(cancellation)
                        cancellation.attachNativeCancel { native.cancelGeneration(nativeHandle, requestId) }
                        try {
                            val answer = native.generateStreaming(
                                nativeHandle, requestPrompt, 512, 0.72f, requestId
                            ) { chunk ->
                                if (!cancellation.isCancelled() && chunk.isNotEmpty()) onChunk(chunk)
                            }
                            if (cancellation.isCancelled()) throw CancellationException("MANA inference request cancelled")
                            require(answer.isNotBlank()) { "llama.cpp returned an empty response." }
                            llamaHistory += prompt to answer
                            while (llamaHistory.size > MAX_LLAMA_HISTORY_TURNS) llamaHistory.removeAt(0)
                        } finally {
                            cancellation.detachNativeCancel()
                            activeNativeCancellation.compareAndSet(cancellation, null)
                        }
                    } else {
                        val active = conversation ?: error("Сначала импортируй совместимую .gguf или .litertlm модель.")
                        runBlocking {
                            val generationJob = checkNotNull(coroutineContext[Job])
                            activeJobs.add(generationJob)
                            cancellation.attach(generationJob)
                            try {
                                active.sendMessageAsync(prompt).collect { message -> onChunk(message.toString()) }
                            } finally {
                                activeJobs.remove(generationJob)
                            }
                        }
                    }
                    complete(Result.success(Unit))
                } catch (error: Exception) {
                    complete(Result.failure(error))
                }
            }
        } catch (rejected: RejectedExecutionException) {
            cancellation.cancel()
            complete(Result.failure(IllegalStateException("MANA local inference runtime is shutting down", rejected)))
        }
        return cancellation
    }

    private fun closeLoaded() {
        try { conversation?.close() } catch (_: Exception) { }
        conversation = null
        try { engine?.close() } catch (_: Exception) { }
        engine = null
        val nativeHandle = llamaModelHandle
        if (nativeHandle != null) runCatching { llamaRuntime?.releaseModel(nativeHandle) }
        llamaModelHandle = null
        llamaRuntime = null
        llamaHistory.clear()
        loadedModel = null
        loadedBackend = null
    }

    private fun buildLlamaPrompt(currentUserPrompt: String): String {
        var remaining = MAX_LLAMA_PROMPT_CHARS - ManaPersona.SYSTEM_PROMPT.length - currentUserPrompt.length
        require(remaining >= 0) {
            "Запрос слишком длинный для текущего локального контекста. Раздели его на части."
        }

        val selectedHistory = mutableListOf<Pair<String, String>>()
        for ((user, assistant) in llamaHistory.asReversed()) {
            val turnSize = user.length + assistant.length
            if (turnSize > remaining) break
            selectedHistory.add(0, user to assistant)
            remaining -= turnSize
        }

        val messages = buildList {
            add(ManaLlamaChatMessage("system", ManaPersona.SYSTEM_PROMPT))
            selectedHistory.forEach { (user, assistant) ->
                add(ManaLlamaChatMessage("user", user))
                add(ManaLlamaChatMessage("assistant", assistant))
            }
            add(ManaLlamaChatMessage("user", currentUserPrompt))
        }
        return ManaLlamaChatEnvelope.encode(messages)
    }

    private fun createConversation(engine: Engine): Conversation =
        engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(ManaPersona.SYSTEM_PROMPT),
                samplerConfig = SamplerConfig(topK = 40, topP = 0.92, temperature = 0.72)
            )
        )

    private fun createEngineWithFallback(modelFile: File): Triple<Engine, Conversation, String> {
        var gpuFailure: Throwable? = null
        var gpuEngine: Engine? = null
        try {
            gpuEngine = Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.GPU(), cacheDir = cacheDirectory.absolutePath))
            gpuEngine.initialize()
            val conversation = createConversation(gpuEngine)
            return Triple(gpuEngine, conversation, "GPU")
        } catch (error: Exception) {
            gpuFailure = error
            try { gpuEngine?.close() } catch (_: Exception) { }
        } catch (error: LinkageError) {
            gpuFailure = error
            try { gpuEngine?.close() } catch (_: Exception) { }
        }

        // Use up to six CPU worker threads on devices that expose them. On the
        // eight-core RMX5566 this reserves room for Android/UI while giving local
        // local inference a bounded CPU budget; smaller devices use their real core count.
        val cpuThreadCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1).coerceAtMost(6)
        android.util.Log.i("MANA-LiteRT-LM", "Starting CPU fallback with $cpuThreadCount worker threads")
        val cpuEngine = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(threadCount = cpuThreadCount),
                cacheDir = cacheDirectory.absolutePath
            )
        )
        try {
            cpuEngine.initialize()
            val conversation = createConversation(cpuEngine)
            return Triple(cpuEngine, conversation, "CPU")
        } catch (error: Exception) {
            try { cpuEngine.close() } catch (_: Exception) { }
            throw IllegalStateException(
                "GPU backend failed (${gpuFailure?.message}); CPU fallback failed (${error.message})",
                error
            )
        }
    }

    override fun shutdown() {
        activeNativeCancellation.getAndSet(null)?.cancel()
        activeJobs.forEach { it.cancel(CancellationException("MANA local runtime is shutting down")) }
        if (closed.compareAndSet(false, true)) {
            executor.execute { closeLoaded() }
            executor.shutdown()
        }
    }

    private companion object {
        const val MAX_LLAMA_HISTORY_TURNS = 4
        const val MAX_LLAMA_PROMPT_CHARS = 16_000
    }
}