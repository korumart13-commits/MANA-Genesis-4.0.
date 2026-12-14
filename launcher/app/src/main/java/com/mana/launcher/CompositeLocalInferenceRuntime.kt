package com.mana.launcher

import java.io.File
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.CancellationException

/**
 * One local inference contract over multiple replaceable model backends.
 *
 * Composite operations are serialized until their asynchronous native callbacks settle.
 * A backend remains owned until unload succeeds, including after a partially failed load.
 */
class CompositeLocalInferenceRuntime(
    private val liteRt: LocalInferenceRuntime,
    private val llamaCpp: LocalInferenceRuntime
) : LocalInferenceRuntime {
    private val active = AtomicReference<LocalInferenceRuntime?>(null)
    private val closed = AtomicBoolean(false)
    private val backendsShutdown = AtomicBoolean(false)
    private val operationLock = Any()
    private val operations = ArrayDeque<QueuedOperation>()
    private var operationRunning = false
    /** Number of generate() calls that have not yet returned their native cancellation handle. */
    private var generationStarts = 0
    private val ownedBackends = Collections.newSetFromMap(
        IdentityHashMap<LocalInferenceRuntime, Boolean>()
    )
    private val activeGenerations = Collections.newSetFromMap(
        IdentityHashMap<LocalInferenceCancellation, Boolean>()
    )

    /** Cancel in-flight inference before a backend is unloaded or replaced. */
    private fun cancelActiveGenerations() {
        val pending = synchronized(operationLock) {
            activeGenerations.toList().also { activeGenerations.clear() }
        }
        pending.forEach(LocalInferenceCancellation::cancel)
    }

    private data class QueuedOperation(
        val start: ((() -> Unit) -> Unit),
        val reject: () -> Unit
    )

    override fun isReady(): Boolean = active.get()?.isReady() == true

    override fun modelName(): String? = active.get()?.modelName()

    private fun enqueue(start: ((() -> Unit) -> Unit), reject: () -> Unit) {
        val accepted = synchronized(operationLock) {
            if (closed.get()) false
            else {
                operations.addLast(QueuedOperation(start, reject))
                true
            }
        }
        if (!accepted) {
            reject()
            return
        }
        runNext()
    }

    private fun runNext() {
        val operation = synchronized(operationLock) {
            if (operationRunning || generationStarts > 0 || operations.isEmpty()) return
            operationRunning = true
            operations.removeFirst()
        }
        val finished = AtomicBoolean(false)
        val finish = {
            if (finished.compareAndSet(false, true)) {
                synchronized(operationLock) { operationRunning = false }
                runNext()
            }
        }
        try {
            operation.start(finish)
        } catch (error: Exception) {
            operation.reject()
            finish()
        }
    }

    private fun unloadOwnedThen(
        target: LocalInferenceRuntime?,
        callback: (Result<Unit>) -> Unit
    ) {
        val pending = synchronized(operationLock) { ownedBackends.filter { it !== target } }
        fun unloadAt(index: Int) {
            if (index >= pending.size) {
                callback(Result.success(Unit))
                return
            }
            val backend = pending[index]
            val settled = AtomicBoolean(false)
            fun finishBackend(result: Result<Unit>) {
                if (!settled.compareAndSet(false, true)) return
                if (result.isSuccess) {
                    synchronized(operationLock) { ownedBackends.remove(backend) }
                    unloadAt(index + 1)
                } else {
                    callback(Result.failure(result.exceptionOrNull()
                        ?: IllegalStateException("Local backend unload failed.")))
                }
            }
            try {
                backend.unload(::finishBackend)
            } catch (error: Exception) {
                finishBackend(Result.failure(error))
            }
        }
        unloadAt(0)
    }

    override fun load(modelFile: File, callback: (Result<String>) -> Unit) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<String>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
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

        enqueue(start = { finish ->
            if (closed.get()) {
                complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
                finish()
                return@enqueue
            }
            cancelActiveGenerations()
            active.set(null)
            unloadOwnedThen(target = null) { cleanup ->
                if (cleanup.isFailure) {
                    complete(Result.failure(cleanup.exceptionOrNull()
                        ?: IllegalStateException("Could not release the previous local model.")))
                    finish()
                    return@unloadOwnedThen
                }
                if (closed.get()) {
                    complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
                    finish()
                    return@unloadOwnedThen
                }
                synchronized(operationLock) { ownedBackends.add(target) }
                val loadSettled = AtomicBoolean(false)
                try {
                    target.load(modelFile) loadCallback@{ result ->
                        if (!loadSettled.compareAndSet(false, true)) return@loadCallback
                        if (closed.get()) {
                            active.set(null)
                            // A native load may complete after shutdown was requested.
                            // Shut that backend down again so late allocation is not retained.
                            runCatching { target.shutdown() }
                            complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
                        } else if (result.isSuccess) {
                            active.set(target)
                            complete(result)
                        } else {
                            active.set(null)
                            complete(result)
                        }
                        finish()
                    }
                } catch (error: Exception) {
                    active.set(null)
                    complete(Result.failure(error))
                    finish()
                }
            }
        }, reject = {
            complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
        })
    }

    override fun generate(
        prompt: String,
        onChunk: (String) -> Unit,
        callback: (Result<Unit>) -> Unit
    ): LocalInferenceCancellation {
        val cancellation = LocalInferenceCancellation()
        var rejection: String? = null
        val selected = synchronized(operationLock) {
            when {
                closed.get() -> {
                    rejection = "MANA local inference is shut down."
                    null
                }
                operationRunning || operations.isNotEmpty() -> {
                    rejection = "Local model is changing; retry inference when the switch completes."
                    null
                }
                else -> active.get()?.takeIf { it.isReady() }?.also {
                    activeGenerations.add(cancellation)
                    generationStarts += 1
                } ?: run {
                    rejection = "No verified local model is loaded."
                    null
                }
            }
        }
        if (selected == null) {
            runCatching {
                callback(Result.failure(IllegalStateException(rejection ?: "Local inference is unavailable.")))
            }
            cancellation.cancel()
            return cancellation
        }

        val completed = AtomicBoolean(false)
        val backendAttached = AtomicBoolean(false)
        val startSettled = AtomicBoolean(false)
        fun finishGenerationStart() {
            if (startSettled.compareAndSet(false, true)) {
                val shutdownNow = synchronized(operationLock) {
                    generationStarts = (generationStarts - 1).coerceAtLeast(0)
                    closed.get() && generationStarts == 0
                }
                if (shutdownNow) shutdownBackendsOnce() else runNext()
            }
        }
        fun releaseGenerationWhenSettled() {
            if (completed.get() && backendAttached.get()) {
                synchronized(operationLock) { activeGenerations.remove(cancellation) }
            }
        }
        cancellation.onCancel {
            if (completed.compareAndSet(false, true)) {
                runCatching { callback(Result.failure(CancellationException("Local inference was cancelled."))) }
            }
            releaseGenerationWhenSettled()
        }
        try {
            if (cancellation.isCancelled()) {
                if (completed.compareAndSet(false, true)) {
                    runCatching { callback(Result.failure(IllegalStateException("Inference was cancelled before native startup."))) }
                }
                backendAttached.set(true)
                releaseGenerationWhenSettled()
                finishGenerationStart()
                return cancellation
            }
            val backendCancellation = selected.generate(
                prompt,
                onChunk = { chunk -> if (!cancellation.isCancelled()) runCatching { onChunk(chunk) } },
                callback = { result ->
                    if (completed.compareAndSet(false, true)) {
                        runCatching { callback(result) }
                    }
                    releaseGenerationWhenSettled()
                }
            )
            cancellation.attach(backendCancellation::cancel)
            backendAttached.set(true)
            releaseGenerationWhenSettled()
            finishGenerationStart()
        } catch (error: Exception) {
            backendAttached.set(true)
            if (completed.compareAndSet(false, true)) {
                runCatching { callback(Result.failure(error)) }
            }
            releaseGenerationWhenSettled()
            finishGenerationStart()
        }
        return cancellation
    }

    override fun unload(callback: (Result<Unit>) -> Unit) {
        val completed = AtomicBoolean(false)
        fun complete(result: Result<Unit>) {
            if (completed.compareAndSet(false, true)) runCatching { callback(result) }
        }
        enqueue(start = { finish ->
            cancelActiveGenerations()
            active.set(null)
            val backends = if (liteRt === llamaCpp) listOf(liteRt) else listOf(liteRt, llamaCpp)
            val failures = AtomicReference<Throwable?>(null)
            val remaining = AtomicInteger(backends.size)
            if (backends.isEmpty()) {
                complete(Result.success(Unit))
                finish()
                return@enqueue
            }
            backends.forEach { backend ->
                val backendCompleted = AtomicBoolean(false)
                fun settle(result: Result<Unit>) {
                    if (!backendCompleted.compareAndSet(false, true)) return
                    if (result.isSuccess) {
                        synchronized(operationLock) { ownedBackends.remove(backend) }
                    } else {
                        failures.compareAndSet(null, result.exceptionOrNull()
                            ?: IllegalStateException("Local backend unload failed."))
                        synchronized(operationLock) { ownedBackends.add(backend) }
                    }
                    if (remaining.decrementAndGet() == 0) {
                        val failure = failures.get()
                        if (failure == null) complete(Result.success(Unit))
                        else complete(Result.failure(failure))
                        finish()
                    }
                }
                try {
                    backend.unload(::settle)
                } catch (error: Exception) {
                    settle(Result.failure(error))
                }
            }
        }, reject = {
            complete(Result.failure(IllegalStateException("MANA local inference is shut down.")))
        })
    }

    private fun shutdownBackendsOnce() {
        if (backendsShutdown.compareAndSet(false, true)) {
            runCatching { liteRt.shutdown() }
            if (llamaCpp !== liteRt) runCatching { llamaCpp.shutdown() }
        }
    }

    override fun shutdown() {
        if (closed.compareAndSet(false, true)) {
            active.set(null)
            cancelActiveGenerations()
            val (rejected, shutdownNow) = synchronized(operationLock) {
                val queued = operations.toList()
                operations.clear()
                ownedBackends.clear()
                queued to (generationStarts == 0)
            }
            rejected.forEach { runCatching { it.reject() } }
            if (shutdownNow) shutdownBackendsOnce()
        }
    }
}
