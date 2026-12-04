package com.mana.launcher

import com.mana.brain.BrainRequest
import com.mana.brain.BrainResponse
import com.mana.brain.InferenceProvider
import com.mana.brain.ManaBrain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Routes requests through MANA Brain: the configured local runtime is always attempted first.
 * Cloud providers are optional and require per-request consent.
 */
class ManaBrainBridge(
    private val localRuntime: LocalInferenceRuntime,
    private val cloudProviders: List<InferenceProvider> = emptyList(),
    private val additionalLocalProviders: List<InferenceProvider> = emptyList()
) {
    constructor(localRuntime: LocalInferenceRuntime, cloudProvider: InferenceProvider?) :
        this(localRuntime, listOfNotNull(cloudProvider))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean(false)

    suspend fun respondDetailed(
        prompt: String,
        allowCloud: Boolean = false,
        sensitive: Boolean = false,
        preferredCloudProvider: String? = null,
        onChunk: (String) -> Unit = {}
    ): BrainResponse {
        check(!closed.get()) { "MANA Brain bridge is shut down" }
        val localProvider = object : InferenceProvider {
            override val id: String = "local-runtime"
            override fun isAvailable(): Boolean = localRuntime.isReady()

            override suspend fun generate(prompt: String): String =
                suspendCancellableCoroutine { continuation ->
                    val output = StringBuilder()
                    val cancellation = localRuntime.generate(
                        prompt,
                        onChunk = { chunk ->
                            output.append(chunk)
                            onChunk(chunk)
                        },
                        callback = { result ->
                            result.fold(
                                onSuccess = {
                                    if (continuation.isActive) continuation.resume(output.toString())
                                },
                                onFailure = { error ->
                                    if (continuation.isActive) continuation.resumeWithException(error)
                                }
                            )
                        }
                    )
                    continuation.invokeOnCancellation { cancellation.cancel() }
                }
        }
        val personaCloudProviders = cloudProviders.map { provider ->
            object : InferenceProvider {
                override val id: String get() = provider.id
                override fun isAvailable(): Boolean = provider.isAvailable()
                override suspend fun generate(prompt: String): String = provider.generate(
                    ManaPersona.SYSTEM_PROMPT + "\n\nЗапрос владельца:\n" + prompt
                )
            }
        }
        val personaLocalProviders = additionalLocalProviders.map { provider ->
            object : InferenceProvider {
                override val id: String get() = provider.id
                override fun isAvailable(): Boolean = provider.isAvailable()
                override suspend fun generate(prompt: String): String = provider.generate(
                    ManaPersona.SYSTEM_PROMPT + "\n\nЗапрос владельца:\n" + prompt
                )
            }
        }
        val localCandidates = listOf(localProvider) + personaLocalProviders
        val combinedLocalProvider = object : InferenceProvider {
            override val id: String = "mana-local-router"
            override fun isAvailable(): Boolean = localCandidates.any { runCatching { it.isAvailable() }.getOrDefault(false) }
            override suspend fun generate(prompt: String): String {
                var lastFailure: Exception? = null
                for (candidate in localCandidates) {
                    if (!runCatching { candidate.isAvailable() }.getOrDefault(false)) continue
                    try {
                        return candidate.generate(prompt)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        lastFailure = failure
                    }
                }
                throw lastFailure ?: IllegalStateException("No local MANA inference provider is available.")
            }
        }
        val response = ManaBrain(combinedLocalProvider, personaCloudProviders).respond(
            BrainRequest(
                prompt = prompt,
                allowCloud = allowCloud,
                sensitive = sensitive,
                preferredCloudProvider = preferredCloudProvider
            )
        )
        if (!response.local) onChunk(response.text)
        return response
    }

    /**
     * Runs exactly one selected local provider with the MANA persona. There is deliberately
     * no router fallback: callers use this for provider-specific health probes.
     */
    suspend fun probeLocalProvider(providerId: String, prompt: String): String {
        check(!closed.get()) { "MANA Brain bridge is shut down" }
        require(providerId.isNotBlank() && providerId.length <= 96)
        require(prompt.isNotBlank() && prompt.length <= 4_000)
        val provider = additionalLocalProviders.firstOrNull { it.id == providerId }
            ?: error("Requested local provider is not registered.")
        check(runCatching { provider.isAvailable() }.getOrDefault(false)) {
            "Requested local provider is not currently available."
        }
        return provider.generate(
            ManaPersona.SYSTEM_PROMPT + "\n\nЗапрос владельца:\n" + prompt
        )
    }

    /**
     * Executes only the installed LiteRT-LM runtime (the primary MANA model path).
     * This is used by Shogun's explicit local-inference probe and cannot fall back
     * to GGUF, loopback services or cloud providers.
     */
    suspend fun probePrimaryLiteRtModel(prompt: String): String {
        check(!closed.get()) { "MANA Brain bridge is shut down" }
        require(prompt.isNotBlank() && prompt.length <= 4_000)
        check(localRuntime.isReady()) { "Gemma 4 LiteRT-LM is not loaded in the primary local runtime." }
        return suspendCancellableCoroutine { continuation ->
            val output = StringBuilder()
            val cancellation = localRuntime.generate(
                prompt,
                onChunk = { chunk -> synchronized(output) { output.append(chunk) } },
                callback = { result ->
                    result.fold(
                        onSuccess = {
                            val answer = synchronized(output) { output.toString().trim() }
                            if (continuation.isActive) {
                                if (answer.isNotBlank()) continuation.resume(answer)
                                else continuation.resumeWithException(
                                    IllegalStateException("Gemma 4 LiteRT-LM returned an empty response.")
                                )
                            }
                        },
                        onFailure = { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    )
                }
            )
            continuation.invokeOnCancellation { cancellation.cancel() }
        }
    }

    fun respond(
        prompt: String,
        allowCloud: Boolean = false,
        sensitive: Boolean = false,
        preferredCloudProvider: String? = null,
        onChunk: (String) -> Unit,
        callback: (Result<Unit>) -> Unit
    ) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (completed.compareAndSet(false, true)) {
                runCatching { callback(result) }
            }
        }

        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA Brain bridge is shut down")))
            return
        }

        val job = scope.launch {
            try {
                if (closed.get()) {
                    complete(Result.failure(IllegalStateException("MANA Brain bridge is shut down")))
                    return@launch
                }
                respondDetailed(prompt, allowCloud, sensitive, preferredCloudProvider, onChunk)
                complete(Result.success(Unit))
            } catch (error: Exception) {
                complete(Result.failure(error))
            }
        }
        // A scope cancelled between the closed check and launch must still complete the caller.
        job.invokeOnCompletion { cause ->
            if (cause != null) complete(Result.failure(cause))
        }
    }

    /** True when a local model or at least one explicitly configured cloud fallback is ready. */
    fun isAvailable(): Boolean = !closed.get() && (localRuntime.isReady() || additionalLocalProviders.any { runCatching { it.isAvailable() }.getOrDefault(false) } || cloudProviders.any { it.isAvailable() })

    fun shutdown() {
        if (closed.compareAndSet(false, true)) scope.cancel()
    }
}
