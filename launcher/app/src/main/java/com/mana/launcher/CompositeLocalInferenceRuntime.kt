package com.mana.launcher

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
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
    private val closed = AtomicBoolean(false)

    override fun isReady(): Boolean = active.get()?.isReady() == true

    override fun modelName(): String? = active.get()?.modelName()

    override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
        if (closed.get()) {
            callback(Result.failure(IllegalStateException("MANA local inference is shut down.")))
            return
        }

        val target = when (modelFile.extension.lowercase()) {
            "gguf" -> llamaCpp
            "litertlm" -> liteRt
            else -> {
                callback(Result.failure(
                    IllegalArgumentException("Supported local model formats are .gguf and .litertlm.")
                ))
                return
            }
        }

        val previous = active.get()
        fun loadSelected() {
            if (closed.get()) {
                callback(Result.failure(IllegalStateException("MANA local inference is shut down.")))
                return
            }
            target.load(modelFile) { result ->
                result.onSuccess { active.set(target) }
                callback(result)
            }
        }

        if (previous != null && previous !== target) {
            active.compareAndSet(previous, null)
            previous.unload { result ->
                result.fold(
                    onSuccess = { loadSelected() },
                    onFailure = { error -> callback(Result.failure(error)) }
                )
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
            callback(Result.failure(IllegalStateException("MANA local inference is shut down.")))
            return LocalInferenceCancellation().apply { cancel() }
        }
        val selected = active.get()
        if (selected == null || !selected.isReady()) {
            callback(Result.failure(IllegalStateException("No verified local model is loaded.")))
            return LocalInferenceCancellation()
        }
        return selected.generate(prompt, onChunk, callback)
    }

    override fun unload(callback: (Result<Unit>) -> Unit) {
        active.set(null)
        liteRt.unload { first ->
            llamaCpp.unload { second ->
                val failure = first.exceptionOrNull() ?: second.exceptionOrNull()
                if (failure == null) callback(Result.success(Unit))
                else callback(Result.failure(failure))
            }
        }
    }

    override fun shutdown() {
        if (closed.compareAndSet(false, true)) {
            active.set(null)
            liteRt.shutdown()
            llamaCpp.shutdown()
        }
    }
}
