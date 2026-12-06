package com.mana.launcher

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaHermesAdapterTest {
    private class FakeRuntime(private val events: List<HermesRuntimeEvent>) : HermesAgentRuntime {
        val results = mutableListOf<ManaToolResult>()
        override suspend fun run(
            request: ManaAgentRequest,
            emit: suspend (HermesRuntimeEvent) -> Unit
        ) {
            events.forEach { emit(it) }
        }
        override suspend fun submitToolResult(requestId: String, callId: String, result: ManaToolResult) {
            results += result
        }
    }

    private fun proposal(
        callId: String = "call-1",
        toolId: String = "file.read",
        arguments: String = """{"path":"notes.txt"}"""
    ) = HermesToolProposal(
        callId = callId,
        toolId = toolId,
        argumentsJson = arguments,
        requiredCapabilities = setOf("files.read"),
        sensitivity = ManaToolSensitivity.PERSONAL_DATA
    )

    private val request = ManaAgentRequest(
        requestId = "request-1",
        sessionId = "session-1",
        messages = listOf(ManaAgentMessage("user", "Read my note"))
    )

    @Test fun toolExecutesOnlyAfterCapabilityGateAllowsIt() = runBlocking {
        val runtime = FakeRuntime(listOf(HermesRuntimeEvent.ToolCall(proposal())))
        var executions = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { executions++; ManaToolResult(true, "note contents") }
        )
        val events = mutableListOf<ManaAgentEvent>()
        adapter.execute(request) { events += it }
        assertEquals(1, executions)
        assertEquals("note contents", runtime.results.single().output)
        assertTrue(events.any { it is ManaAgentEvent.ToolFinished })
    }

    @Test fun deniedCapabilityPreventsToolExecution() = runBlocking {
        val runtime = FakeRuntime(listOf(HermesRuntimeEvent.ToolCall(proposal())))
        var executions = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.failure(SecurityException("Permission required")) },
            ManaToolExecutor { executions++; ManaToolResult(true, "should not happen") }
        )
        val events = mutableListOf<ManaAgentEvent>()
        adapter.execute(request) { events += it }
        assertEquals(0, executions)
        assertEquals(false, runtime.results.single().success)
        assertTrue(events.any { it is ManaAgentEvent.ToolRejected })
    }

    @Test fun malformedJsonIsRejectedBeforeAuthorization() = runBlocking {
        val runtime = FakeRuntime(listOf(HermesRuntimeEvent.ToolCall(proposal(arguments = "not-json"))))
        var gateCalls = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { gateCalls++; Result.success(Unit) },
            ManaToolExecutor { error("must not execute") }
        )
        adapter.execute(request) {}
        assertEquals(0, gateCalls)
        assertEquals(false, runtime.results.single().success)
    }

    @Test fun duplicateCallIdsAreExecutedOnlyOnce() = runBlocking {
        val runtime = FakeRuntime(listOf(
            HermesRuntimeEvent.ToolCall(proposal()),
            HermesRuntimeEvent.ToolCall(proposal())
        ))
        var executions = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { executions++; ManaToolResult(true, "ok") }
        )
        adapter.execute(request) {}
        assertEquals(1, executions)
        assertEquals(2, runtime.results.size)
    }

    @Test fun textDeltasAreForwardedAndRuntimeFailureIsContained() = runBlocking {
        val runtime = object : HermesAgentRuntime {
            override suspend fun run(request: ManaAgentRequest, emit: suspend (HermesRuntimeEvent) -> Unit) {
                emit(HermesRuntimeEvent.TextDelta("Привет"))
                error("runtime stopped")
            }
            override suspend fun submitToolResult(requestId: String, callId: String, result: ManaToolResult) = Unit
        }
        val events = mutableListOf<ManaAgentEvent>()
        ManaHermesAdapter(runtime, ManaCapabilityGate { Result.success(Unit) }, ManaToolExecutor { ManaToolResult(true, "") })
            .execute(request) { events += it }
        assertTrue(events.any { it == ManaAgentEvent.TextDelta("Привет") })
        assertTrue(events.any { it is ManaAgentEvent.Failed })
    }
    @Test fun toolCallBudgetRejectsCallsBeyondConfiguredLimit() = runBlocking {
        val runtime = FakeRuntime(listOf(
            HermesRuntimeEvent.ToolCall(proposal(callId = "call-1")),
            HermesRuntimeEvent.ToolCall(proposal(callId = "call-2"))
        ))
        var executions = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { executions++; ManaToolResult(true, "ok") }
        )
        adapter.execute(request.copy(maxToolCalls = 1)) {}
        assertEquals(1, executions)
        assertEquals(2, runtime.results.size)
        assertEquals(false, runtime.results.last().success)
    }

    @Test fun unsupportedMessageRoleIsRejectedBeforeRuntimeStarts() = runBlocking {
        var runtimeStarted = false
        val runtime = object : HermesAgentRuntime {
            override suspend fun run(request: ManaAgentRequest, emit: suspend (HermesRuntimeEvent) -> Unit) {
                runtimeStarted = true
            }
            override suspend fun submitToolResult(requestId: String, callId: String, result: ManaToolResult) = Unit
        }
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { ManaToolResult(true, "") }
        )
        try {
            adapter.execute(request.copy(messages = listOf(ManaAgentMessage("developer", "not allowed")))) {}
        } catch (_: IllegalArgumentException) {
            // Expected: reject unsupported roles before invoking the runtime.
        }
        assertEquals(false, runtimeStarted)
    }
    @Test fun defaultRequestDoesNotImposeAnArtificialToolCallCeiling() = runBlocking {
        val events = List(40) { index ->
            HermesRuntimeEvent.ToolCall(proposal(callId = "call-$index"))
        }
        val runtime = FakeRuntime(events)
        var executions = 0
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { executions++; ManaToolResult(true, "ok") }
        )
        adapter.execute(request) {}
        assertEquals(40, executions)
        assertEquals(40, runtime.results.size)
        assertTrue(runtime.results.all { it.success })
    }

    @Test fun preservesLargeStreamChunksAndExpandedCapabilitySets() = runBlocking {
        val longText = "x".repeat(20_000)
        val expandedProposal = proposal().copy(
            requiredCapabilities = (1..24).map { "cap.$it" }.toSet()
        )
        val runtime = FakeRuntime(listOf(
            HermesRuntimeEvent.TextDelta(longText),
            HermesRuntimeEvent.ToolCall(expandedProposal)
        ))
        var executed = false
        val receivedText = StringBuilder()
        val adapter = ManaHermesAdapter(
            runtime,
            ManaCapabilityGate { Result.success(Unit) },
            ManaToolExecutor { executed = true; ManaToolResult(true, "ok") }
        )
        adapter.execute(request) { event ->
            if (event is ManaAgentEvent.TextDelta) receivedText.append(event.text)
        }
        assertEquals(longText, receivedText.toString())
        assertTrue(executed)
    }


}
