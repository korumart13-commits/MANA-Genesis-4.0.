package com.mana.rebuild.core

import org.junit.Assert.*
import org.junit.Test

class ManaTaskTest {
    @Test
    fun acceptsValidRequest() {
        val request = ManaTaskRequest(id = "task-1", input = "Привет")
        assertEquals(256, request.maxOutputUnits)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankInput() {
        ManaTaskRequest(id = "task-1", input = " ")
    }

    @Test
    fun terminalStatesCannotRestart() {
        assertFalse(ManaTaskTransitions.canTransition(ManaTaskState.SUCCEEDED, ManaTaskState.RUNNING))
        assertFalse(ManaTaskTransitions.canTransition(ManaTaskState.CANCELLED, ManaTaskState.QUEUED))
    }

    @Test
    fun runningTaskCanBeCancelled() {
        assertTrue(ManaTaskTransitions.canTransition(ManaTaskState.RUNNING, ManaTaskState.CANCELLED))
    }

    @Test
    fun cancellationIsObservable() {
        val cancellation = ManaCancellation()
        assertFalse(cancellation.isCancelled())
        cancellation.cancel()
        assertTrue(cancellation.isCancelled())
    }
}
