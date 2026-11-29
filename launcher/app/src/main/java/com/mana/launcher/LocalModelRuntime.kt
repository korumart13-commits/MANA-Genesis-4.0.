package com.mana.launcher

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** Owns LiteRT-LM Engine and Conversation on one dedicated background thread. */
class LocalModelRuntime(private val cacheDirectory: File) : LocalInferenceRuntime {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "MANA-LiteRT-LM") }
    private val closed = AtomicBoolean(false)
    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null
    @Volatile private var loadedModel: File? = null
    @Volatile private var loadedBackend: String? = null
    private val activeJobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()


    override fun isReady(): Boolean = conversation != null && loadedModel?.isFile == true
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
        if (!modelFile.isFile || !modelFile.canRead()) {
            complete(Result.failure(IllegalArgumentException("Файл модели недоступен для чтения.")))
            return
        }
        if (!modelFile.extension.equals("litertlm", ignoreCase = true)) {
            complete(Result.failure(IllegalArgumentException("Выбери файл с расширением .litertlm.")))
            return
        }
        if (modelFile.length() <= 0L) {
            complete(Result.failure(IllegalArgumentException("Файл модели пуст.")))
            return
        }
        try {
            executor.execute {
                try {
                    closeLoaded()
                    cacheDirectory.mkdirs()
                    val (candidate, newConversation, backendName) = createEngineWithFallback(modelFile)
                    engine = candidate
                    conversation = newConversation
                    loadedModel = modelFile
                    loadedBackend = backendName
                    complete(Result.success("${modelFile.name} · ${backendName}"))
                } catch (error: OutOfMemoryError) {
                    closeLoaded()
                    complete(Result.failure(IllegalStateException(
                        "Недостаточно памяти для загрузки локальной модели. MANA освободила ресурсы; попробуй позже или выбери более компактную модель.",
                        error
                    )))
                } catch (error: LinkageError) {
                    closeLoaded()
                    complete(Result.failure(IllegalStateException(
                        "Нативный LiteRT-LM runtime недоступен или несовместим с этой архитектурой устройства.",
                        error
                    )))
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
                if (cancellation.isCancelled()) return@execute
                try {
                    val active = conversation ?: error("Сначала загрузи файл модели .litertlm.")
                    require(prompt.isNotBlank()) { "Пустой запрос." }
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
                    complete(Result.success(Unit))
                } catch (error: OutOfMemoryError) {
                    closeLoaded()
                    complete(Result.failure(IllegalStateException(
                        "Во время локальной генерации закончилась память. Движок остановлен безопасно; повтори запрос после освобождения памяти.",
                        error
                    )))
                } catch (error: LinkageError) {
                    closeLoaded()
                    complete(Result.failure(IllegalStateException(
                        "Ошибка нативного LiteRT-LM во время генерации. Локальный движок остановлен; требуется диагностика.",
                        error
                    )))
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

    private fun closeQuietly(close: () -> Unit) {
        try {
            close()
        } catch (_: Exception) {
            // Best-effort native cleanup; the caller will publish the primary failure.
        } catch (_: LinkageError) {
            // A missing/incompatible native symbol must not escape cleanup.
        } catch (_: OutOfMemoryError) {
            // Do not turn a resource failure into a second process-level failure.
        }
    }

    private fun closeLoaded() {
        val oldConversation = conversation
        val oldEngine = engine
        conversation = null
        engine = null
        loadedModel = null
        loadedBackend = null
        closeQuietly { oldConversation?.close() }
        closeQuietly { oldEngine?.close() }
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
            closeQuietly { gpuEngine?.close() }
        } catch (error: LinkageError) {
            gpuFailure = error
            try { gpuEngine?.close() } catch (_: Exception) { }
        } catch (error: OutOfMemoryError) {
            try { gpuEngine?.close() } catch (_: Exception) { }
            throw IllegalStateException(
                "Недостаточно памяти для инициализации Gemma на GPU; CPU fallback не запускается, чтобы не усугубить нехватку памяти.",
                error
            )
        }

        val cpuEngine = Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.CPU(), cacheDir = cacheDirectory.absolutePath))
        try {
            cpuEngine.initialize()
            val conversation = createConversation(cpuEngine)
            return Triple(cpuEngine, conversation, "CPU")
        } catch (error: OutOfMemoryError) {
            closeQuietly { cpuEngine.close() }
            throw IllegalStateException("Недостаточно памяти для инициализации Gemma на CPU.", error)
        } catch (error: LinkageError) {
            try { cpuEngine.close() } catch (_: Exception) { }
            throw IllegalStateException(
                "LiteRT-LM native runtime is incompatible: GPU failed (${gpuFailure?.message}); CPU failed (${error.message})",
                error
            )
        } catch (error: Exception) {
            try { cpuEngine.close() } catch (_: Exception) { }
            throw IllegalStateException(
                "GPU backend failed (${gpuFailure?.message}); CPU fallback failed (${error.message})",
                error
            )
        }
    }

    override fun shutdown() {
        activeJobs.forEach { it.cancel(CancellationException("MANA local runtime is shutting down")) }
        if (closed.compareAndSet(false, true)) {
            executor.execute { closeLoaded() }
            executor.shutdown()
        }
    }
}