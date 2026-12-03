package com.mana.os.core

import java.time.Instant
import kotlinx.coroutines.CancellationException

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
    /** Opt in only for deterministic, independent tools with no shared side effects. */
    val parallelSafe: Boolean get() = false
    fun execute(input: String): String
}

/**
 * Permission-gated capability registry. Every invocation is checked against explicit
 * grants; registration alone never grants permission. This is a host-side policy layer,
 * not a replacement for Android permissions, Binder identity checks, or SELinux.
 */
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
        check(decision.effect == SecurityEffect.ALLOW) { "Hydra invocation denied: ${decision.reason}" }
        val output = tool.execute(call.input)
        return ManaHydraResult(tool.id, output, now)
    }

    fun isParallelSafe(toolId: String): Boolean =
        synchronized(this) { tools[toolId]?.parallelSafe ?: false }

    @Synchronized
    fun registeredTools(): List<String> = tools.keys.toList()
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
 * no generated shell/code is executed. Each Hydra call independently passes authorization.
 */
class ManaShogun(private val hydra: ManaHydraRegistry) {
    fun execute(task: ShogunTask): ShogunTaskReport {
        val results = mutableListOf<ManaHydraResult>()
        for (call in task.calls) {
            try {
                results += hydra.invoke(call)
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

    /**
     * Parallel path is explicit and fail-closed: every tool must opt in as parallel-safe.
     * Each call still passes through the same authorization/audit path as serial execution.
     */
    suspend fun executeParallel(
        task: ShogunTask,
        workers: ManaParallelWorkerPool,
        parallelism: Int = ManaParallelWorkerPool.DEFAULT_MAX_PARALLELISM
    ): ShogunTaskReport {
        if (task.calls.any { !hydra.isParallelSafe(it.toolId) }) {
            return ShogunTaskReport(
                taskId = task.id,
                results = emptyList(),
                completed = false,
                failure = "Parallel execution denied: task contains a tool not declared parallel-safe"
            )
        }
        val outcomes = try {
            workers.execute(task.calls, parallelism) { call -> hydra.invoke(call) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return ShogunTaskReport(
                taskId = task.id,
                results = emptyList(),
                completed = false,
                failure = failure.message ?: failure::class.java.simpleName
            )
        }
        val results = outcomes.mapNotNull { it.value }
        val failures = outcomes.filterNot { it.succeeded }
        return ShogunTaskReport(
            taskId = task.id,
            results = results,
            completed = failures.isEmpty(),
            failure = failures.firstOrNull()?.failure
        )
    }

    /**
     * Executes Brain-planned dependency waves. A wave runs concurrently only if every
     * member's Hydra tool explicitly opts in; otherwise the whole wave is serial.
     * Failure stops dependent waves. Every invocation is re-authorized by Hydra.
     */
    suspend fun executePlan(
        plan: ShogunExecutionPlan,
        workers: ManaParallelWorkerPool,
        parallelism: Int = ManaParallelWorkerPool.DEFAULT_MAX_PARALLELISM
    ): ShogunPlanReport {
        val results = linkedMapOf<String, ManaHydraResult>()
        val completed = mutableListOf<String>()
        for (wave in ShogunExecutionPlan.topologicalWaves(plan.steps)) {
            val canRunTogether = wave.size > 1 && wave.all { hydra.isParallelSafe(it.call.toolId) }
            if (canRunTogether) {
                val outcomes = try {
                    workers.execute(wave, parallelism) { step -> hydra.invoke(step.call) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    return ShogunPlanReport(plan.id, results, completed, wave.first().id,
                        failure.message ?: failure::class.java.simpleName)
                }
                val failed = outcomes.indexOfFirst { !it.succeeded }
                outcomes.forEachIndexed { index, outcome ->
                    outcome.value?.let { results[wave[index].id] = it; completed += wave[index].id }
                }
                if (failed >= 0) {
                    return ShogunPlanReport(plan.id, results, completed, wave[failed].id,
                        outcomes[failed].failure ?: "Subtask failed")
                }
            } else {
                for (step in wave) {
                    try {
                        results[step.id] = hydra.invoke(step.call)
                        completed += step.id
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        return ShogunPlanReport(plan.id, results, completed, step.id,
                            failure.message ?: failure::class.java.simpleName)
                    }
                }
            }
        }
        return ShogunPlanReport(plan.id, results, completed)
    }
}


/** A typed, validated dependency graph proposed by the Brain planner. */
data class ShogunPlannedCall(
    val id: String,
    val call: ManaHydraCall,
    val dependsOn: List<String> = emptyList()
) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}")))
        require(dependsOn.distinct().size == dependsOn.size)
        require(id !in dependsOn)
    }
}

data class ShogunExecutionPlan(
    val id: String,
    val objective: String,
    val steps: List<ShogunPlannedCall>
) {
    init {
        require(id.isNotBlank() && objective.isNotBlank())
        require(steps.isNotEmpty() && steps.size <= MAX_STEPS)
        val ids = steps.map { it.id }
        require(ids.distinct().size == ids.size) { "Duplicate Shogun plan step id" }
        require(steps.all { step -> step.dependsOn.all { it in ids } }) { "Unknown Shogun plan dependency" }
        require(steps.none { it.id in it.dependsOn }) { "Self dependency is not allowed" }
        topologicalWaves(steps)
    }

    companion object {
        const val MAX_STEPS = 32

        /** Stable topological waves; rejects cycles before any tool is invoked. */
        fun topologicalWaves(steps: List<ShogunPlannedCall>): List<List<ShogunPlannedCall>> {
            val remaining = steps.associateBy { it.id }.toMutableMap()
            val completed = linkedSetOf<String>()
            val waves = mutableListOf<List<ShogunPlannedCall>>()
            while (remaining.isNotEmpty()) {
                val ready = steps.filter { it.id in remaining && completed.containsAll(it.dependsOn) }
                require(ready.isNotEmpty()) { "Cyclic Shogun plan dependencies" }
                waves += ready
                ready.forEach { completed += it.id; remaining.remove(it.id) }
            }
            return waves
        }
    }
}

fun interface ShogunTaskDecomposer {
    /** Brain returns typed tool calls only; it cannot provide executable code or shell commands. */
    suspend fun decompose(objective: String): ShogunExecutionPlan
}

data class ShogunPlanReport(
    val planId: String,
    val resultsByStep: Map<String, ManaHydraResult>,
    val completedSteps: List<String>,
    val failedStep: String? = null,
    val failure: String? = null
) {
    val completed: Boolean get() = failedStep == null && completedSteps.size == resultsByStep.size
}
