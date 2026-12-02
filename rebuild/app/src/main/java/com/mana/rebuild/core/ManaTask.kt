package com.mana.rebuild.core

/**
 * Platform-neutral contracts for MANA task orchestration.
 * This is deterministic application logic, not a language model.
 */
enum class ManaTaskState {
    CREATED, QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED
}

data class ManaTaskRequest(
    val id: String,
    val input: String,
    val maxOutputUnits: Int = 256,
    val timeoutMillis: Long = 30_000L
) {
    init {
        require(id.isNotBlank()) { "Task id must not be blank" }
        require(input.isNotBlank()) { "Task input must not be blank" }
        require(maxOutputUnits in 1..8192) { "Output budget is outside the supported range" }
        require(timeoutMillis in 1L..300_000L) { "Timeout is outside the supported range" }
    }
}

object ManaTaskTransitions {
    private val allowed = mapOf(
        ManaTaskState.CREATED to setOf(ManaTaskState.QUEUED, ManaTaskState.CANCELLED, ManaTaskState.FAILED),
        ManaTaskState.QUEUED to setOf(ManaTaskState.RUNNING, ManaTaskState.CANCELLED, ManaTaskState.FAILED),
        ManaTaskState.RUNNING to setOf(ManaTaskState.SUCCEEDED, ManaTaskState.FAILED, ManaTaskState.CANCELLED),
        ManaTaskState.SUCCEEDED to emptySet(),
        ManaTaskState.FAILED to emptySet(),
        ManaTaskState.CANCELLED to emptySet()
    )

    fun canTransition(from: ManaTaskState, to: ManaTaskState): Boolean =
        allowed[from]?.contains(to) == true

    fun requireTransition(from: ManaTaskState, to: ManaTaskState) {
        require(canTransition(from, to)) { "Illegal MANA task transition: $from -> $to" }
    }
}

/** Cooperative cancellation primitive; workers must check it between bounded operations. */
class ManaCancellation {
    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    fun isCancelled(): Boolean = cancelled

    fun throwIfCancelled() {
        if (isCancelled()) throw ManaTaskCancelledException()
    }
}

class ManaTaskCancelledException : RuntimeException("MANA task was cancelled")
