package com.mana.launcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Version-independent boundary between MANA Brain and an Hermes-compatible agent runtime.
 *
 * The runtime is deliberately unable to invoke Android APIs or MANA tools directly:
 * it can only propose a tool call, which must pass MANA's capability gate first.
 */
data class ManaAgentMessage(
    val role: String,
    val content: String
)

data class ManaAgentRequest(
    val requestId: String,
    val sessionId: String,
    val messages: List<ManaAgentMessage>,
    /** Optional owner-configured per-request budget; null preserves the runtime's full tool capability. */
    val maxToolCalls: Int? = null
)

enum class ManaToolSensitivity {
    PUBLIC,
    PERSONAL_DATA,
    DEVICE_CONTROL,
    EXTERNAL_SIDE_EFFECT
}

data class HermesToolProposal(
    val callId: String,
    val toolId: String,
    val argumentsJson: String,
    val requiredCapabilities: Set<String>,
    val sensitivity: ManaToolSensitivity
)

sealed interface HermesRuntimeEvent {
    data class TextDelta(val text: String) : HermesRuntimeEvent
    data class ToolCall(val proposal: HermesToolProposal) : HermesRuntimeEvent
    data class Warning(val message: String) : HermesRuntimeEvent
    data object Completed : HermesRuntimeEvent
}

sealed interface ManaAgentEvent {
    data class TextDelta(val text: String) : ManaAgentEvent
    data class ToolStarted(val callId: String, val toolId: String) : ManaAgentEvent
    data class ToolFinished(val callId: String, val toolId: String, val result: String) : ManaAgentEvent
    data class ToolRejected(val callId: String, val toolId: String, val reason: String) : ManaAgentEvent
    data class Warning(val message: String) : ManaAgentEvent
    data object Completed : ManaAgentEvent
    data class Failed(val message: String) : ManaAgentEvent
}

data class ManaToolResult(
    val success: Boolean,
    val output: String
)

interface HermesAgentRuntime {
    suspend fun run(
        request: ManaAgentRequest,
        emit: suspend (HermesRuntimeEvent) -> Unit
    )

    /** Returns the result envelope to the agent runtime; it must not be shown as user text. */
    suspend fun submitToolResult(requestId: String, callId: String, result: ManaToolResult)
}

fun interface ManaCapabilityGate {
    suspend fun authorize(proposal: HermesToolProposal): Result<Unit>
}

fun interface ManaToolExecutor {
    suspend fun execute(proposal: HermesToolProposal): ManaToolResult
}

/**
 * MANA-owned adapter. All proposals are validated, authorized and bounded here.
 * No raw Hermes event or tool result is trusted as a system instruction.
 */
class ManaHermesAdapter(
    private val runtime: HermesAgentRuntime,
    private val capabilityGate: ManaCapabilityGate,
    private val toolExecutor: ManaToolExecutor
) {
    suspend fun execute(
        request: ManaAgentRequest,
        emit: suspend (ManaAgentEvent) -> Unit
    ) {
        require(request.requestId.isNotBlank()) { "requestId must not be blank" }
        require(request.sessionId.isNotBlank()) { "sessionId must not be blank" }
        require(request.messages.isNotEmpty()) { "At least one message is required" }
        require(request.messages.size <= 128) { "Too many conversation messages" }
        require(request.messages.all { it.role in setOf("system", "user", "assistant", "tool") }) {
            "Unsupported conversation role"
        }
        require(request.messages.all { it.content.length <= 128 * 1024 }) {
            "Conversation message exceeds size limit"
        }
        require(request.maxToolCalls == null || request.maxToolCalls >= 0) { "maxToolCalls cannot be negative" }

        val seenCallIds = mutableSetOf<String>()
        var toolCallCount = 0L
        val eventMutex = Mutex()

        try {
            runtime.run(request) { event ->
                eventMutex.withLock {
                when (event) {
                    is HermesRuntimeEvent.TextDelta -> {
                        if (event.text.isNotEmpty()) emit(ManaAgentEvent.TextDelta(event.text.take(MAX_TEXT_DELTA_CHARS)))
                    }
                    is HermesRuntimeEvent.Warning -> emit(ManaAgentEvent.Warning(event.message.take(500)))
                    HermesRuntimeEvent.Completed -> emit(ManaAgentEvent.Completed)
                    is HermesRuntimeEvent.ToolCall -> {
                        val proposal = event.proposal
                        val validationError = validateProposal(proposal)
                        if (validationError != null) {
                            emit(ManaAgentEvent.ToolRejected(proposal.callId, proposal.toolId, validationError))
                            runtime.submitToolResult(
                                request.requestId,
                                proposal.callId,
                                ManaToolResult(false, validationError)
                            )
                        } else if (!seenCallIds.add(proposal.callId)) {
                            emit(ManaAgentEvent.ToolRejected(proposal.callId, proposal.toolId, "Duplicate tool call ID"))
                            runtime.submitToolResult(
                                request.requestId,
                                proposal.callId,
                                ManaToolResult(false, "Duplicate tool call ID")
                            )
                        } else if ((++toolCallCount).let { count -> request.maxToolCalls?.let { count > it.toLong() } == true }) {
                            emit(ManaAgentEvent.ToolRejected(proposal.callId, proposal.toolId, "Tool call limit exceeded"))
                            runtime.submitToolResult(
                                request.requestId,
                                proposal.callId,
                                ManaToolResult(false, "Tool call limit exceeded")
                            )
                        } else {
                            val authorization = try {
                                capabilityGate.authorize(proposal)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                Result.failure(error)
                            }
                            if (authorization.isFailure) {
                                val reason = authorization.exceptionOrNull()?.message
                                    ?.take(300) ?: "Capability denied"
                                emit(ManaAgentEvent.ToolRejected(proposal.callId, proposal.toolId, reason))
                                runtime.submitToolResult(
                                    request.requestId,
                                    proposal.callId,
                                    ManaToolResult(false, reason)
                                )
                            } else {
                                emit(ManaAgentEvent.ToolStarted(proposal.callId, proposal.toolId))
                                val result = try {
                                    toolExecutor.execute(proposal)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    ManaToolResult(false, error.message?.take(500) ?: "Tool execution failed")
                                }
                                runtime.submitToolResult(request.requestId, proposal.callId, result)
                                emit(ManaAgentEvent.ToolFinished(
                                    proposal.callId,
                                    proposal.toolId,
                                    result.output.take(4_000)
                                ))
                            }
                        }
                    }
                }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            emit(ManaAgentEvent.Failed(error.message?.take(500) ?: "Hermes runtime failed"))
        }
    }

    private fun validateProposal(proposal: HermesToolProposal): String? {
        if (!proposal.callId.matches(Regex("[A-Za-z0-9._:-]{1,128}"))) return "Invalid tool call ID"
        if (!proposal.toolId.matches(Regex("[A-Za-z0-9_.-]{1,128}"))) return "Invalid tool ID"
        if (proposal.argumentsJson.length > MAX_ARGUMENT_BYTES) return "Tool arguments exceed size limit"
        if (proposal.requiredCapabilities.size > MAX_CAPABILITIES) return "Too many required capabilities"
        if (proposal.requiredCapabilities.any { !it.matches(Regex("[a-z0-9_.:-]{1,96}")) }) {
            return "Invalid capability identifier"
        }
        return try {
            JSONObject(proposal.argumentsJson)
            null
        } catch (_: Exception) {
            "Tool arguments must be a JSON object"
        }
    }

    private companion object {
        const val MAX_ARGUMENT_BYTES = 64 * 1024
        const val MAX_TEXT_DELTA_CHARS = 16 * 1024
        const val MAX_CAPABILITIES = 16
    }
}
