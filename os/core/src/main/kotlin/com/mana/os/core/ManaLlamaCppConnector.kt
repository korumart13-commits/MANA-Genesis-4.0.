package com.mana.os.core

import java.io.File

/**
 * Narrow native boundary around llama.cpp. The JVM core can be tested with a fake
 * implementation; Android production wiring supplies the JNI implementation.
 */
interface ManaLlamaCppRuntime {
    fun loadModel(modelPath: String, contextSize: Int, threads: Int): Long
    fun generate(
        modelHandle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        requestId: Long
    ): String
    fun cancelGeneration(modelHandle: Long, requestId: Long) {}
    fun releaseModel(modelHandle: Long)
}

/**
 * JNI binding contract. The shared library "mana_llama_jni" must be packaged for the
 * target ABI and linked against a verified llama.cpp build before this can run on-device.
 */
class JniManaLlamaCppRuntime : ManaLlamaCppRuntime {
    private external fun nativeLoadModel(modelPath: String, contextSize: Int, threads: Int): Long
    private external fun nativeGenerate(
        modelHandle: Long, prompt: String, maxTokens: Int, temperature: Float, requestId: Long
    ): String
    private external fun nativeCancelGeneration(modelHandle: Long, requestId: Long)
    private external fun nativeReleaseModel(modelHandle: Long)

    override fun loadModel(modelPath: String, contextSize: Int, threads: Int): Long =
        nativeLoadModel(modelPath, contextSize, threads)

    override fun generate(
        modelHandle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        requestId: Long
    ): String = nativeGenerate(modelHandle, prompt, maxTokens, temperature, requestId)

    override fun cancelGeneration(modelHandle: Long, requestId: Long) =
        nativeCancelGeneration(modelHandle, requestId)

    override fun releaseModel(modelHandle: Long) = nativeReleaseModel(modelHandle)

    init { loadLibrary() }

    companion object {
        @Volatile private var loaded = false

        @Synchronized
        fun loadLibrary() {
            if (!loaded) {
                System.loadLibrary("mana_llama_jni")
                loaded = true
            }
        }
    }
}

/**
 * Resource estimates supplied by the selected model manifest. The model's actual
 * KV-cache footprint must be benchmarked for its architecture and quantization.
 */
data class ManaLlamaCppResourceProfile(
    val bytesPerCachedToken: Long,
    val contextTokens: Int = 2_048,
    val outputTokens: Int = 512,
    val priority: ManaTaskPriority = ManaTaskPriority.NORMAL,
    val requestedAccelerator: String? = null
) {
    init {
        require(bytesPerCachedToken > 0L)
        require(contextTokens in 256..32_768)
        require(outputTokens in 1..8_192)
    }
}

/**
 * Local-only chat connector for a verified GGUF model. It does not download models,
 * execute shell commands, or route prompts to a network. When a resource governor is
 * configured, each request re-evaluates the device budget and applies context/thread limits.
 */
class ManaLlamaCppConnector(
    private val modelFile: File,
    private val runtime: ManaLlamaCppRuntime,
    private val contextSize: Int = 2_048,
    private val threads: Int = 4,
    private val maxTokens: Int = 512,
    private val temperature: Float = 0.7f,
    private val resourceGovernor: ManaEngineResourceGovernor? = null,
    private val resourceProfile: ManaLlamaCppResourceProfile? = null
) : ManaServiceConnector, AutoCloseable {
    override val descriptor = ManaConnectorDescriptor(
        id = "local.llama_cpp",
        displayName = "MANA Local llama.cpp",
        kind = ManaConnectorKind.AI_MODEL,
        capabilities = setOf("chat.respond"),
        state = ManaConnectorState.DISABLED,
        supportsSensitiveData = true
    )

    private val lock = Any()
    @Volatile private var modelHandle: Long? = null
    private var loadedContextSize: Int? = null
    private var loadedThreads: Int? = null
    private val requestIds = java.util.concurrent.atomic.AtomicLong(0L)
    private val cancellationLock = Any()
    private var cancellationRequestedBeforeStart = false
    @Volatile private var executionPending: Boolean = false
    @Volatile private var activeRequestId: Long = 0L

    init {
        require(contextSize in 256..32_768)
        require(threads in 1..64)
        require(maxTokens in 1..8_192)
        require(temperature.isFinite() && temperature in 0.0f..2.0f)
        require((resourceGovernor == null) == (resourceProfile == null)) {
            "A resource governor and model resource profile must be supplied together."
        }
        require(modelFile.name.endsWith(".gguf", ignoreCase = true)) {
            "llama.cpp requires a GGUF model file"
        }
    }

    /**
     * Load and initialize the native GGUF model without generating a response.
     * Android adapters use this during model selection so "ready" means native load succeeded.
     */
    suspend fun prepare(): ManaInferenceBudget? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            synchronized(lock) {
                val file = verifiedModelFile()
                val budget = evaluateBudget(file)
                ensureModelLoaded(file, budget)
                budget
            }
        }

    override suspend fun execute(capability: String, request: String): String {
        require(capability == "chat.respond") { "Unsupported local model capability" }
        val parsed = parseRequest(request)
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            synchronized(lock) {
                synchronized(cancellationLock) { executionPending = true }
                try {
                    val file = verifiedModelFile()
                    val budget = evaluateBudget(file)
                    val handle = ensureModelLoaded(file, budget)
                    val effectiveMaxTokens = budget?.outputTokens ?: maxTokens
                    val requestId = requestIds.incrementAndGet().also {
                        check(it > 0L) { "llama.cpp request identifier overflowed" }
                    }
                    synchronized(cancellationLock) {
                        activeRequestId = requestId
                        if (cancellationRequestedBeforeStart) {
                            runtime.cancelGeneration(handle, requestId)
                            cancellationRequestedBeforeStart = false
                        }
                    }
                    runtime.generate(handle, parsed.prompt, effectiveMaxTokens, temperature, requestId)
                        .also { output ->
                            require(output.isNotBlank()) { "llama.cpp returned an empty response" }
                        }
                } finally {
                    synchronized(cancellationLock) {
                        activeRequestId = 0L
                        executionPending = false
                    }
                }
            }
        }
    }

    private fun verifiedModelFile(): File {
        val file = modelFile.canonicalFile
        require(file.isFile && file.canRead()) { "Local GGUF model is missing or unreadable" }
        require(file.length() > 0L) { "Local GGUF model file is empty" }
        return file
    }

    private fun evaluateBudget(file: File): ManaInferenceBudget? =
        resourceGovernor?.let { governor ->
            val profile = checkNotNull(resourceProfile)
            governor.evaluate(
                ManaInferenceDemand(
                    modelWeightsBytes = file.length(),
                    modelAlreadyLoaded = modelHandle != null,
                    bytesPerCachedToken = profile.bytesPerCachedToken,
                    requestedContextTokens = profile.contextTokens,
                    requestedOutputTokens = profile.outputTokens,
                    priority = profile.priority,
                    requestedAccelerator = profile.requestedAccelerator
                )
            ).also { decision ->
                check(decision.allowed) {
                    "MANA resource governor denied local inference: " + decision.reason
                }
            }
        }

    private fun ensureModelLoaded(file: File, budget: ManaInferenceBudget?): Long {
        val effectiveContext = budget?.let { it.contextTokens + it.outputTokens } ?: contextSize
        val effectiveThreads = budget?.cpuThreads ?: threads

        if (modelHandle != null &&
            (loadedContextSize != effectiveContext || loadedThreads != effectiveThreads)
        ) {
            runtime.releaseModel(checkNotNull(modelHandle))
            modelHandle = null
            loadedContextSize = null
            loadedThreads = null
        }

        return modelHandle ?: runtime.loadModel(file.absolutePath, effectiveContext, effectiveThreads)
            .also { loaded ->
                check(loaded != 0L) { "llama.cpp failed to load the GGUF model" }
                modelHandle = loaded
                loadedContextSize = effectiveContext
                loadedThreads = effectiveThreads
            }
    }

    /** Request cancellation of the currently running native decode loop, if one exists. */
    fun cancelCurrent() {
        synchronized(cancellationLock) {
            val requestId = activeRequestId
            val handle = modelHandle
            if (requestId > 0L && handle != null) {
                runCatching { runtime.cancelGeneration(handle, requestId) }
            } else if (executionPending) {
                // Covers cancellation while the model is being (re)loaded and before
                // nativeGenerate is entered, without poisoning a later unrelated request.
                cancellationRequestedBeforeStart = true
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            modelHandle?.let(runtime::releaseModel)
            modelHandle = null
            loadedContextSize = null
            loadedThreads = null
        }
    }

    private data class ParsedRequest(val sensitive: Boolean, val prompt: String)

    private fun parseRequest(payload: String): ParsedRequest {
        require(payload.length <= 32_128) { "Reasoning payload is too large" }
        val first = payload.indexOf('\n')
        val second = if (first >= 0) payload.indexOf('\n', first + 1) else -1
        val third = if (second >= 0) payload.indexOf('\n', second + 1) else -1
        require(first >= 0 && second >= 0 && third >= 0) { "Malformed MANA reasoning envelope" }
        require(payload.substring(0, first) == "MANA-REASONING/1") { "Unsupported reasoning envelope" }
        val sensitivity = payload.substring(first + 1, second)
        require(sensitivity == "sensitive=true" || sensitivity == "sensitive=false") {
            "Malformed sensitivity field"
        }
        val lengthLine = payload.substring(second + 1, third)
        require(lengthLine.startsWith("prompt-length=")) { "Missing prompt length" }
        val expectedLength = lengthLine.removePrefix("prompt-length=").toIntOrNull()
            ?: error("Invalid prompt length")
        val prompt = payload.substring(third + 1)
        require(expectedLength == prompt.length && prompt.isNotBlank()) {
            "Prompt length does not match the reasoning envelope"
        }
        return ParsedRequest(sensitivity == "sensitive=true", prompt)
    }
}
