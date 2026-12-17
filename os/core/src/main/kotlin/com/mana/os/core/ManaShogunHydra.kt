package com.mana.os.core

import java.time.Clock
import java.time.Instant

data class ManaHydraCall(
    val toolId: String,
    val principal: String,
    val input: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL
)

data class ManaHydraResult(val toolId: String, val output: String, val completedAt: Instant)

interface ManaHydraTool {
    val id: String
    val capability: SecurityCapability

    /** Trusted host metadata; the model cannot lower this requirement in its plan. */
    val requiresOwnerApproval: Boolean
        get() = capability.action in setOf(
            SecurityAction.EXECUTE,
            SecurityAction.DELETE,
            SecurityAction.SHARE,
            SecurityAction.NETWORK
        )

    fun execute(input: String): String
}

/**
 * Permission-gated capability registry. Every invocation is checked against explicit
 * grants; registration alone never grants permission. This is a host-side policy layer,
 * not a replacement for Android permissions, Binder identity checks, or SELinux.
 */
class ManaHydraAuthorizationException(message: String) : SecurityException(message)

class ManaHydraRegistry(private val security: ManaSecurityService) {
    private val tools = linkedMapOf<String, ManaHydraTool>()

    @Synchronized
    fun register(tool: ManaHydraTool) {
        require(tool.id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(tool.id !in tools) { "Duplicate Hydra tool: ${tool.id}" }
        tools[tool.id] = tool
    }

    fun invoke(call: ManaHydraCall, now: Instant = Instant.now()): ManaHydraResult {
        val tool = synchronized(this) { tools[call.toolId] } ?: error("Unknown Hydra tool: ${call.toolId}")
        val capability = tool.capability.copy(principal = call.principal)
        val decision = security.authorize(capability, call.sensitivity, now)
        if (decision.effect != SecurityEffect.ALLOW) {
            throw ManaHydraAuthorizationException("Hydra invocation denied: ${decision.reason}")
        }
        val output = tool.execute(call.input)
        return ManaHydraResult(tool.id, output, now)
    }

    @Synchronized
    fun registeredTools(): List<String> = tools.keys.toList()

    /** Returns descriptive metadata only for tools that explicitly provide it. */
    @Synchronized
    fun registeredToolDescriptors(): List<ManaCapabilityDescriptor> =
        tools.values.mapNotNull { (it as? ManaDescribedHydraTool)?.descriptor }

    @Synchronized
    fun requiresOwnerApproval(toolId: String): Boolean =
        tools[toolId]?.requiresOwnerApproval ?: error("Unknown Hydra tool: $toolId")

    /** Deterministic direct execution is restricted to capabilities that are strictly read-only. */
    @Synchronized
    fun isReadOnlyCapability(toolId: String): Boolean {
        val tool = tools[toolId] ?: error("Unknown Hydra tool: $toolId")
        return tool.capability.action == SecurityAction.READ && !tool.requiresOwnerApproval
    }
}

data class ShogunTask(val id: String, val objective: String, val calls: List<ManaHydraCall>) {
    init {
        require(id.isNotBlank() && objective.isNotBlank())
    }
}

data class ShogunTaskReport(
    val taskId: String,
    val results: List<ManaHydraResult>,
    val completed: Boolean,
    val failure: String? = null
)

/**
 * Deterministic Shogun execution coordinator. Planning is supplied as typed calls;
 * no generated shell/code is executed. Every Hydra call independently passes
 * authorization, and high-impact tools additionally require fresh owner approval.
 */
class ManaShogun(private val hydra: ManaHydraRegistry) {
    fun availableCapabilities(): List<String> = hydra.registeredTools()

    fun execute(
        plan: ManaExecutionPlan,
        approvalPort: ManaActionApprovalPort = ManaDenyAllActionApprovals,
        clock: Clock = Clock.systemUTC(),
        maximumActions: Int = ManaExecutionPlan.DEFAULT_MAX_ACTIONS
    ): ManaExecutionReport = ManaExecutionPlanExecutor(hydra, clock, maximumActions).execute(plan, approvalPort)

    /**
     * Compatibility path for older typed tasks. It deliberately shares the same
     * trusted Hydra approval metadata as the newer execution-plan path; a capability
     * grant alone is not treated as fresh confirmation for high-impact operations.
     */
    fun execute(
        task: ShogunTask,
        approvalPort: ManaActionApprovalPort = ManaDenyAllActionApprovals,
        clock: Clock = Clock.systemUTC()
    ): ShogunTaskReport {
        val results = mutableListOf<ManaHydraResult>()
        for ((index, call) in task.calls.withIndex()) {
            try {
                val approvalRequired = hydra.requiresOwnerApproval(call.toolId)
                if (approvalRequired) {
                    val action = ManaPlannedAction(
                        id = "task-action-$index",
                        toolId = call.toolId,
                        principal = call.principal,
                        input = call.input,
                        sensitivity = call.sensitivity,
                        requiresOwnerApproval = true
                    )
                    val approved = runCatching { approvalPort.approve(action) }.getOrDefault(false)
                    if (!approved) {
                        return ShogunTaskReport(
                            taskId = task.id,
                            results = results.toList(),
                            completed = false,
                            failure = "Fresh owner approval was not granted for ${call.toolId}."
                        )
                    }
                }
                results += hydra.invoke(call, clock.instant())
            } catch (failure: Exception) {
                return ShogunTaskReport(
                    taskId = task.id,
                    results = results.toList(),
                    completed = false,
                    failure = failure.message ?: failure::class.java.simpleName
                )
            }
        }
        return ShogunTaskReport(task.id, results.toList(), completed = true)
    }
}
