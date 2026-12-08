package com.mana.os.core

import java.time.Clock
import java.time.Instant

/**
 * A model-independent description of a goal MANA should accomplish.
 * A planner may use a local model, a deterministic workflow, or a future
 * Hermes-compatible adapter; the execution contract remains owned by MANA.
 */
data class ManaTaskPlanningRequest(
    val id: String,
    val objective: String,
    /** Authenticated caller identity supplied by the trusted host, never by the model. */
    val principal: String,
    val constraints: List<String> = emptyList(),
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}")))
        require(objective.isNotBlank() && objective.length <= 8_000)
        require(principal.isNotBlank() && principal.length <= 128)
        require(constraints.size <= 32)
        require(constraints.all { it.length <= 1_000 })
    }
}

/** Structured, typed actions only; generated source code and shell commands are not executable actions. */
data class ManaPlannedAction(
    val id: String,
    val toolId: String,
    val principal: String,
    val input: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    val dependsOn: Set<String> = emptySet(),
    val requiresOwnerApproval: Boolean = false
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{0,63}")))
        require(toolId.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(principal.isNotBlank() && principal.length <= 128)
        require(input.length <= 32_000)
        require(id !in dependsOn)
        require(dependsOn.size <= 64)
        require(dependsOn.all { it.matches(Regex("[a-z][a-z0-9_.-]{0,63}")) })
    }
}

data class ManaExecutionPlan(
    val id: String,
    val objective: String,
    val actions: List<ManaPlannedAction>
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}")))
        require(objective.isNotBlank() && objective.length <= 8_000)
        require(actions.isNotEmpty() && actions.size <= DEFAULT_MAX_ACTIONS)
        require(actions.map { it.id }.distinct().size == actions.size) {
            "Execution action identifiers must be unique."
        }
    }

    companion object {
        const val DEFAULT_MAX_ACTIONS = 64
    }
}

/** The planner receives only the currently registered capability IDs, never raw Android privileges. */
fun interface ManaTaskPlanner {
    suspend fun createPlan(
        request: ManaTaskPlanningRequest,
        availableCapabilityIds: List<String>
    ): ManaExecutionPlan
}

/** Separate from Hydra grants: high-impact actions may require a fresh owner confirmation. */
fun interface ManaActionApprovalPort {
    fun approve(action: ManaPlannedAction): Boolean
}

object ManaDenyAllActionApprovals : ManaActionApprovalPort {
    override fun approve(action: ManaPlannedAction): Boolean = false
}

enum class ManaPlannedActionState { SUCCEEDED, BLOCKED, FAILED, SKIPPED }

data class ManaPlannedActionResult(
    val actionId: String,
    val toolId: String,
    val state: ManaPlannedActionState,
    val result: ManaHydraResult? = null,
    val detail: String? = null
)

data class ManaExecutionReport(
    val planId: String,
    val objective: String,
    val actionResults: List<ManaPlannedActionResult>,
    val completed: Boolean,
    val finishedAt: Instant
)

/**
 * The project-owned goal-to-capability execution boundary.
 * It validates a planner's structured plan before any tool is invoked.
 */
class ManaEngineExecutionCore(
    private val shogun: ManaShogun,
    private val planner: ManaTaskPlanner,
    private val approvalPort: ManaActionApprovalPort = ManaDenyAllActionApprovals,
    private val clock: Clock = Clock.systemUTC(),
    private val maximumActions: Int = ManaExecutionPlan.DEFAULT_MAX_ACTIONS
) {
    init { require(maximumActions in 1..ManaExecutionPlan.DEFAULT_MAX_ACTIONS) }

    suspend fun execute(request: ManaTaskPlanningRequest): ManaExecutionReport {
        val available = shogun.availableCapabilities()
        val plan = planner.createPlan(request, available)
        require(plan.id == request.id) { "Planner returned a plan for a different request." }
        require(plan.objective == request.objective) { "Planner changed the requested objective." }
        require(plan.actions.size <= maximumActions) { "Planner exceeded the configured action budget." }
        require(plan.actions.all { it.principal == request.principal }) {
            "Planner attempted to change the authenticated caller identity."
        }
        require(plan.actions.all { it.sensitivity.level >= request.sensitivity.level }) {
            "Planner attempted to lower the request data-sensitivity classification."
        }
        val unknown = plan.actions.map { it.toolId }.distinct().filterNot { it in available }
        require(unknown.isEmpty()) {
            "Planner requested unregistered capabilities: " + unknown.joinToString()
        }
        return shogun.execute(plan, approvalPort, clock, maximumActions)
    }
}

/** Deterministic plan executor. Dependency failures block only dependent actions. */
internal class ManaExecutionPlanExecutor(
    private val hydra: ManaHydraRegistry,
    private val clock: Clock,
    private val maximumActions: Int
) {
    fun execute(
        plan: ManaExecutionPlan,
        approvalPort: ManaActionApprovalPort
    ): ManaExecutionReport {
        require(plan.actions.size <= maximumActions) { "Execution plan exceeds the configured action budget." }
        val order = topologicalOrder(plan)
        val results = linkedMapOf<String, ManaPlannedActionResult>()

        for (action in order) {
            val blockedDependency = action.dependsOn.firstOrNull {
                results[it]?.state != ManaPlannedActionState.SUCCEEDED
            }
            if (blockedDependency != null) {
                results[action.id] = ManaPlannedActionResult(
                    actionId = action.id,
                    toolId = action.toolId,
                    state = ManaPlannedActionState.SKIPPED,
                    detail = "Dependency '" + blockedDependency + "' did not succeed."
                )
                continue
            }

            // Trusted tool metadata cannot be weakened by a model-generated plan.
            val approvalRequired = action.requiresOwnerApproval || hydra.requiresOwnerApproval(action.toolId)
            if (approvalRequired) {
                val approved = runCatching { approvalPort.approve(action) }.getOrDefault(false)
                if (!approved) {
                    results[action.id] = ManaPlannedActionResult(
                        actionId = action.id,
                        toolId = action.toolId,
                        state = ManaPlannedActionState.BLOCKED,
                        detail = "Fresh owner approval was not granted."
                    )
                    continue
                }
            }

            try {
                val hydraResult = hydra.invoke(
                    ManaHydraCall(
                        toolId = action.toolId,
                        principal = action.principal,
                        input = action.input,
                        sensitivity = action.sensitivity
                    ),
                    clock.instant()
                )
                results[action.id] = ManaPlannedActionResult(
                    actionId = action.id,
                    toolId = action.toolId,
                    state = ManaPlannedActionState.SUCCEEDED,
                    result = hydraResult
                )
            } catch (denied: ManaHydraAuthorizationException) {
                results[action.id] = ManaPlannedActionResult(
                    actionId = action.id,
                    toolId = action.toolId,
                    state = ManaPlannedActionState.BLOCKED,
                    detail = denied.message ?: "Hydra authorization denied."
                )
            } catch (failure: Exception) {
                results[action.id] = ManaPlannedActionResult(
                    actionId = action.id,
                    toolId = action.toolId,
                    state = ManaPlannedActionState.FAILED,
                    detail = failure.message ?: failure::class.java.simpleName
                )
            }
        }

        val orderedResults = order.map { results.getValue(it.id) }
        return ManaExecutionReport(
            planId = plan.id,
            objective = plan.objective,
            actionResults = orderedResults,
            completed = orderedResults.all { it.state == ManaPlannedActionState.SUCCEEDED },
            finishedAt = clock.instant()
        )
    }

    private fun topologicalOrder(plan: ManaExecutionPlan): List<ManaPlannedAction> {
        val ids = plan.actions.map { it.id }.toSet()
        val missing = plan.actions.flatMap { it.dependsOn }.filterNot { it in ids }.distinct()
        require(missing.isEmpty()) {
            "Execution plan contains unknown dependencies: " + missing.joinToString()
        }

        val remaining = plan.actions.associate { it.id to it.dependsOn.toMutableSet() }.toMutableMap()
        val ordered = mutableListOf<ManaPlannedAction>()

        while (remaining.isNotEmpty()) {
            val ready = plan.actions.filter { action ->
                action.id in remaining && remaining.getValue(action.id).isEmpty()
            }
            require(ready.isNotEmpty()) { "Execution plan contains a dependency cycle." }
            for (action in ready) {
                ordered += action
                remaining.remove(action.id)
                remaining.values.forEach { it.remove(action.id) }
            }
        }
        return ordered
    }
}
