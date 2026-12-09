package com.mana.launcher

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * One local inference contract over multiple replaceable model backends.
 *
 * Only one model backend stays loaded at a time. Switching between GGUF/llama.cpp and
 * LiteRT-LM first unloads the old model and waits for native cleanup before loading the new one.
 */
class CompositeLocalInferenceRuntime(
    private val liteRt: LocalInferenceRuntime,
    private val llamaCpp: LocalInferenceRuntime
) : LocalInferenceRuntime {
    private val active = AtomicReference<LocalInferenceRuntime?>(null)
    private val loading = AtomicReference<LocalInferenceRuntime?>(null)
    private val closed = AtomicBoolean(false)
    private val operationGeneration = AtomicLong(0L)

    override fun isReady(): Boolean = active.get()?.isReady() == true

    override fun modelName(): String? = active.get()?.modelName()

    override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<String>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }

        if (closed.get()) {
            complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
            return
        }

        val target = when (modelFile.extension.lowercase()) {
            "gguf" -> llamaCpp
            "litertlm" -> liteRt
            else -> {
                complete(Result.failure(
                    IllegalArgumentException("Supported local model formats are .gguf and .litertlm.")
                ))
                return
            }
        }

        val generation = operationGeneration.incrementAndGet()
        val previous = active.getAndSet(null) ?: loading.get()
        fun isCurrent(): Boolean = !closed.get() && operationGeneration.get() == generation

        fun loadSelected() {
            if (!isCurrent()) {
                complete(Result.failure(IllegalStateException("Local model load was superseded.")))
                return
            }
            loading.set(target)
            try {
                target.load(modelFile) backendCallback@{ result ->
                    if (!isCurrent()) {
                        // Keep loading set: the next operation must unload this backend
                        // after its serialized native load has completed.
                        complete(Result.failure(IllegalStateException("Local model load was superseded.")))
                        return@backendCallback
                    }
                    if (result.isSuccess) {
                        active.set(target)
                        loading.compareAndSet(target, null)
                    } else {
                        loading.compareAndSet(target, null)
                    }
                    complete(result)
                }
            } catch (error: Exception) {
                loading.compareAndSet(target, null)
                complete(Result.failure(error))
            }
        }

        if (previous != null && previous !== target) {
            // Retain ownership until unload is confirmed. If native cleanup fails,
            // a later switch retries it instead of silently abandoning a loaded backend.
            loading.set(previous)
            try {
                previous.unload { result ->
                    if (!isCurrent()) {
                        complete(Result.failure(IllegalStateException("Local model load was superseded.")))
                    } else {
                        result.fold(
                            onSuccess = {
                                loading.compareAndSet(previous, null)
                                loadSelected()
                            },
                            onFailure = { error -> complete(Result.failure(error)) }
                        )
                    }
                }
            } catch (error: Exception) {
                complete(Result.failure(error))
            }
        } else {
            loadSelected()
        }
    }

    override fun generate(
        prompt: String,
        onChunk: (String) -> Unit,
        callback: (Result<Unit>) -> Unit
    ): LocalInferenceCancellation {
        if (closed.get()) {
            runCatching { callback(Result.failure(IllegalStateException("MANA local inference is shut down."))) }
            return LocalInferenceCancellation().apply { cancel() }
        }
        val selected = active.get()
        if (selected == null || !selected.isReady()) {
            runCatching { callback(Result.failure(IllegalStateException("No verified local model is loaded."))) }
            return LocalInferenceCancellation()
        }
        return selected.generate(prompt, onChunk, callback)
    }

    override fun unload(callback: (Result<Unit>) -> Unit) {
        operationGeneration.incrementAndGet()
        active.set(null)
        loading.set(null)
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }
        try {
            liteRt.unload { first ->
                try {
                    llamaCpp.unload { second ->
                        val failure = first.exceptionOrNull() ?: second.exceptionOrNull()
                        if (failure == null) complete(Result.success(Unit))
                        else complete(Result.failure(failure))
                    }
                } catch (error: Exception) {
                    complete(Result.failure(first.exceptionOrNull() ?: error))
                }
            }
        } catch (error: Exception) {
            complete(Result.failure(error))
        }
    }

    override fun shutdown() {
        if (closed.compareAndSet(false, true)) {
            operationGeneration.incrementAndGet()
            active.set(null)
            loading.set(null)
            liteRt.shutdown()
            llamaCpp.shutdown()
        }
    }
}
