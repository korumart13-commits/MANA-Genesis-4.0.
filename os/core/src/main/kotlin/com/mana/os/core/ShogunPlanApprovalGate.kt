package com.mana.os.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID

data class ShogunApprovalStep(
    val id: String,
    val toolId: String,
    val principal: String,
    val input: String,
    val sensitivity: String,
    val dependsOn: List<String>
)

data class ShogunApprovalRequest(
    val approvalId: String,
    val planId: String,
    val objective: String,
    val steps: List<ShogunApprovalStep>,
    val fingerprint: String,
    val expiresAt: Instant
)

/**
 * In-memory, one-time owner confirmation for an exact typed Shogun plan.
 * Pending approvals are intentionally lost on process death and fail closed.
 * This gate is an application policy layer, not Android authentication or Binder identity.
 */
class ShogunPlanApprovalGate(
    private val ttl: Duration = DEFAULT_TTL
) {
    private data class Pending(
        val plan: ShogunExecutionPlan,
        val fingerprint: String,
        val expiresAt: Instant
    )

    private val pending = linkedMapOf<String, Pending>()

    init {
        require(!ttl.isNegative && !ttl.isZero && ttl <= MAX_TTL)
    }

    @Synchronized
    fun prepare(plan: ShogunExecutionPlan, now: Instant = Instant.now()): ShogunApprovalRequest {
        expire(now)
        check(pending.size < MAX_PENDING) { "Too many pending Shogun approvals" }
        val id = UUID.randomUUID().toString()
        val expiresAt = now.plus(ttl)
        val fingerprint = fingerprint(plan)
        pending[id] = Pending(plan, fingerprint, expiresAt)
        return ShogunApprovalRequest(
            approvalId = id,
            planId = plan.id,
            objective = plan.objective,
            steps = plan.steps.map {
                ShogunApprovalStep(
                    id = it.id,
                    toolId = it.call.toolId,
                    principal = it.call.principal,
                    input = it.call.input,
                    sensitivity = it.call.sensitivity.name,
                    dependsOn = it.dependsOn.toList()
                )
            },
            fingerprint = fingerprint,
            expiresAt = expiresAt
        )
    }

    /**
     * A false confirmation cancels the pending request. A true confirmation consumes it
     * before returning the plan, so retries/replays cannot execute the same approval twice.
     */
    @Synchronized
    fun approveAndConsume(
        approvalId: String,
        ownerConfirmed: Boolean,
        now: Instant = Instant.now()
    ): ShogunExecutionPlan {
        require(approvalId.isNotBlank())
        val item = pending.remove(approvalId) ?: throw SecurityException("Unknown or already used approval")
        if (!ownerConfirmed) throw SecurityException("Owner did not confirm the plan")
        if (!now.isBefore(item.expiresAt)) throw SecurityException("Owner approval has expired")
        check(fingerprint(item.plan) == item.fingerprint) { "Approved plan integrity check failed" }
        return item.plan
    }

    @Synchronized
    fun pendingCount(now: Instant = Instant.now()): Int {
        expire(now)
        return pending.size
    }

    private fun expire(now: Instant) {
        pending.entries.removeAll { !now.isBefore(it.value.expiresAt) }
    }

    private fun fingerprint(plan: ShogunExecutionPlan): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeUTF(plan.id)
            out.writeUTF(plan.objective)
            out.writeInt(plan.steps.size)
            plan.steps.forEach { step ->
                out.writeUTF(step.id)
                out.writeUTF(step.call.toolId)
                out.writeUTF(step.call.principal)
                out.writeUTF(step.call.input)
                out.writeUTF(step.call.sensitivity.name)
                out.writeInt(step.dependsOn.size)
                step.dependsOn.forEach(out::writeUTF)
            }
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        val DEFAULT_TTL: Duration = Duration.ofMinutes(5)
        val MAX_TTL: Duration = Duration.ofMinutes(15)
        const val MAX_PENDING = 16
    }
}
