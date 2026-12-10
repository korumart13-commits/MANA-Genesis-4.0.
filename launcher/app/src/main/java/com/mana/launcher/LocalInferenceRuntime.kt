package com.mana.launcher

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** A cancellation handle tied to one inference request, never another queued request. */
class LocalInferenceCancellation {
    private val cancelled = AtomicBoolean(false)
    private val cancelAction = AtomicReference<(() -> Unit)?>(null)
    private val cancelObserver = AtomicReference<(() -> Unit)?>(null)

    internal fun onCancel(action: () -> Unit) {
        if (cancelled.get()) {
            runCatching(action)
            return
        }
        cancelObserver.set(action)
        if (cancelled.get() && cancelObserver.compareAndSet(action, null)) {
            runCatching(action)
        }
    }

    internal fun attach(action: () -> Unit) {
        if (cancelled.get()) {
            runCatching(action)
            return
        }
        cancelAction.set(action)
        // Close the race where cancel() wins after the first check but before set().
        // get/compare-and-set ensures the action is invoked by exactly one side.
        if (cancelled.get() && cancelAction.compareAndSet(action, null)) {
            runCatching(action)
        }
    }

    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            // Notify the request owner first so a synchronous native completion
            // triggered by cancellation cannot be reported as a successful result.
            cancelObserver.getAndSet(null)?.let { runCatching(it) }
            cancelAction.getAndSet(null)?.let { runCatching(it) }
        }
    }

    fun isCancelled(): Boolean = cancelled.get()
}

/**
 * Backend-neutral contract for local model execution.
 * Implementations must serialize access to native/runtime state and never block the UI thread.
 */
interface LocalInferenceRuntime {
    fun isReady(): Boolean
    fun modelName(): String?
    fun load(modelFile: File, callback: (Result<String>) -> Unit)
    fun generate(prompt: String, onChunk: (String) -> Unit, callback: (Result<Unit>) -> Unit): LocalInferenceCancellation
    /** Release the currently loaded model while keeping this backend reusable. */
    fun unload(callback: (Result<Unit>) -> Unit = {})
    /** Cancels all outstanding work and releases native resources. */
    fun shutdown()
}
