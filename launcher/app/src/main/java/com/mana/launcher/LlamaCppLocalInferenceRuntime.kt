package com.mana.launcher

import com.mana.os.core.JniManaLlamaCppRuntime
import com.mana.os.core.ManaEngineResourceGovernor
import com.mana.os.core.ManaLlamaCppConnector
import com.mana.os.core.ManaLlamaCppResourceProfile
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking

/**
 * Android local-inference backend for GGUF models through MANA's JNI boundary.
 *
 * The native library is loaded lazily when a GGUF file is selected, so a missing
 * optional native backend cannot prevent the rest of MANA OS from starting.
 */
class LlamaCppLocalInferenceRuntime(
    private val resourceGovernor: ManaEngineResourceGovernor,
    private val profileProvider: (File) -> ManaLlamaCppResourceProfile = {
        // Conservative initial estimate. The model manifest can override this once
        // KV-cache measurements have been recorded for the specific model/quantization.
        ManaLlamaCppResourceProfile(
            bytesPerCachedToken = DEFAULT_BYTES_PER_CACHED_TOKEN,
            contextTokens = DEFAULT_CONTEXT_TOKENS,
            outputTokens = DEFAULT_OUTPUT_TOKENS
        )
    },
    private val nativeRuntimeFactory: () -> com.mana.os.core.ManaLlamaCppRuntime = {
        JniManaLlamaCppRuntime()
    }
) : LocalInferenceRuntime {
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MANA-llama.cpp").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean(false)
    private val activeCancellation = AtomicReference<LocalInferenceCancellation?>(null)

    @Volatile private var connector: ManaLlamaCppConnector? = null
    @Volatile private var loadedModel: File? = null

    override fun isReady(): Boolean =
        connector != null && loadedModel?.let { it.isFile && it.canRead() } == true

    override fun modelName(): String? =
        loadedModel?.let { "${it.name} · llama.cpp CPU" }

    override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<String>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }

        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA llama.cpp runtime is shut down")))
            return
        }
        if (!modelFile.isFile || !modelFile.canRead()) {
            complete(Result.failure(IllegalArgumentException("GGUF model file is missing or unreadable.")))
            return
        }
        if (!modelFile.extension.equals("gguf", ignoreCase = true)) {
            complete(Result.failure(IllegalArgumentException("MANA llama.cpp accepts GGUF model files only.")))
            return
        }

        try {
            executor.execute {
                var candidate: ManaLlamaCppConnector? = null
                try {
                    closeLoaded()
                    val file = modelFile.canonicalFile
                    verifyGgufHeader(file)
                    candidate = ManaLlamaCppConnector(
                        modelFile = file,
                        runtime = nativeRuntimeFactory(),
                        resourceGovernor = resourceGovernor,
                        resourceProfile = profileProvider(file)
                    )
                    runBlocking { candidate.prepare() }
                    check(!closed.get()) { "MANA llama.cpp runtime was shut down while loading." }
                    connector = candidate
                    loadedModel = file
                    complete(Result.success("${file.name} · llama.cpp CPU"))
                } catch (error: OutOfMemoryError) {
                    runCatching { candidate?.close() }
                    complete(Result.failure(
                        IllegalStateException("Not enough memory to initialize this GGUF model.", error)
                    ))
                } catch (error: LinkageError) {
                    runCatching { candidate?.close() }
                    complete(Result.failure(
                        IllegalStateException(
                            "MANA llama.cpp native library is missing or incompatible with this Android ABI.",
                            error
                        )
                    ))
                } catch (error: Exception) {
                    runCatching { candidate?.close() }
                    complete(Result.failure(error))
                }
            }
        } catch (rejected: RejectedExecutionException) {
            complete(Result.failure(IllegalStateException("MANA llama.cpp runtime is shutting down.", rejected)))
        }
    }

    override fun generate(
        prompt: String,
        onChunk: (String) -> Unit,
        callback: (Result<Unit>) -> Unit
    ): LocalInferenceCancellation {
        val cancellation = LocalInferenceCancellation()
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }

        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA llama.cpp runtime is shut down")))
            cancellation.cancel()
            return cancellation
        }
        if (prompt.isBlank() || prompt.length > MAX_PROMPT_CHARS) {
            complete(Result.failure(IllegalArgumentException("Prompt is empty or exceeds the local inference limit.")))
            return cancellation
        }

        try {
            executor.execute {
                if (cancellation.isCancelled()) {
                    complete(Result.failure(CancellationException("MANA local inference was cancelled.")))
                    return@execute
                }
                try {
                    val active = connector ?: error("Load a verified GGUF model before inference.")
                    cancellation.attach { active.cancelCurrent() }
                    if (cancellation.isCancelled()) {
                        complete(Result.failure(CancellationException("MANA local inference was cancelled.")))
                        return@execute
                    }
                    activeCancellation.set(cancellation)

                    val response = runBlocking {
                        active.execute("chat.respond", reasoningEnvelope(prompt))
                    }
                    if (cancellation.isCancelled()) {
                        complete(Result.failure(CancellationException("MANA local inference was cancelled.")))
                    } else {
                        onChunk(response)
                        complete(Result.success(Unit))
                    }
                } catch (error: OutOfMemoryError) {
                    closeLoaded()
                    complete(Result.failure(
                        IllegalStateException("MANA stopped local inference after a memory exhaustion error.", error)
                    ))
                } catch (error: LinkageError) {
                    closeLoaded()
                    complete(Result.failure(
                        IllegalStateException("MANA llama.cpp native inference failed.", error)
                    ))
                } catch (error: Exception) {
                    complete(Result.failure(error))
                } finally {
                    activeCancellation.compareAndSet(cancellation, null)
                }
            }
        } catch (rejected: RejectedExecutionException) {
            complete(Result.failure(IllegalStateException("MANA llama.cpp runtime is shutting down.", rejected)))
        }
        return cancellation
    }

    override fun unload(callback: (Result<Unit>) -> Unit) {
        activeCancellation.get()?.cancel()
        if (closed.get()) {
            runCatching { callback(Result.success(Unit)) }
            return
        }
        try {
            executor.execute {
                try {
                    closeLoaded()
                    runCatching { callback(Result.success(Unit)) }
                } catch (error: Exception) {
                    runCatching { callback(Result.failure(error)) }
                }
            }
        } catch (rejected: RejectedExecutionException) {
            runCatching { callback(Result.failure(rejected)) }
        }
    }

    override fun shutdown() {
        if (closed.compareAndSet(false, true)) {
            activeCancellation.get()?.cancel()
            try {
                executor.execute { closeLoaded() }
            } catch (_: RejectedExecutionException) {
                closeLoaded()
            }
            executor.shutdown()
        }
    }

    private fun closeLoaded() {
        val old = connector
        connector = null
        loadedModel = null
        runCatching { old?.close() }
    }

    private fun verifyGgufHeader(file: File) {
        require(file.length() >= GGUF_HEADER_BYTES) { "GGUF model file is too small to contain a header." }
        val magic = ByteArray(GGUF_HEADER_BYTES)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < magic.size) {
                val read = input.read(magic, offset, magic.size - offset)
                require(read > 0) { "Could not read the GGUF model header." }
                offset += read
            }
        }
        require(magic.contentEquals(GGUF_MAGIC)) { "Selected file does not have the GGUF file signature." }
    }

    private fun reasoningEnvelope(prompt: String): String =
        "MANA-REASONING/1\nsensitive=true\nprompt-length=${prompt.length}\n$prompt"

    companion object {
        private const val GGUF_HEADER_BYTES = 4
        private const val MAX_PROMPT_CHARS = 32_000
        private const val DEFAULT_BYTES_PER_CACHED_TOKEN = 128L * 1024L
        private const val DEFAULT_CONTEXT_TOKENS = 2_048
        private const val DEFAULT_OUTPUT_TOKENS = 512
        private val GGUF_MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
    }
}
