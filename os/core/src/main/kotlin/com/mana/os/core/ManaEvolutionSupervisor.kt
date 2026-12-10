package com.mana.os.core

/**
 * Project-owned self-evolution pipeline. Model output is a proposal, never executable code.
 * A platform adapter supplies patch creation, isolated builds, verification and A/B slot actions.
 */
enum class ManaEvolutionImpact { LOW_RISK, APP_CODE, SYSTEM_IMAGE }

enum class ManaEvolutionState {
    PROPOSED, PATCH_CREATED, BUILT, VERIFIED, STAGED, ACTIVATED, HEALTHY,
    REJECTED, FAILED, ROLLED_BACK, ROLLBACK_FAILED
}

data class ManaEvolutionProposal(
    val id: String,
    val target: String,
    val baseRevision: String,
    val summary: String,
    val impact: ManaEvolutionImpact
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}")))
        require(target.isNotBlank() && target.length <= 160)
        require(baseRevision.isNotBlank() && baseRevision.length <= 160)
        require(summary.isNotBlank() && summary.length <= 2_000)
    }
}

data class ManaEvolutionArtifact(val id: String, val revision: String) {
    init {
        require(id.isNotBlank() && id.length <= 160)
        require(revision.isNotBlank() && revision.length <= 160)
    }
}

data class ManaEvolutionVerification(
    val passed: Boolean,
    val checks: List<String>,
    val detail: String? = null
) {
    init {
        require(checks.size <= 128)
        require(checks.all { it.length <= 240 })
        require(detail == null || detail.length <= 2_000)
    }
}

data class ManaEvolutionResult(
    val proposalId: String,
    val state: ManaEvolutionState,
    val artifact: ManaEvolutionArtifact? = null,
    val slotId: String? = null,
    val detail: String? = null
)

/** All device-specific operations are injected; the core never executes generated shell text. */
interface ManaEvolutionPort {
    fun createPatch(proposal: ManaEvolutionProposal): ManaEvolutionArtifact
    fun build(artifact: ManaEvolutionArtifact): ManaEvolutionArtifact
    fun verify(artifact: ManaEvolutionArtifact): ManaEvolutionVerification
    fun stage(artifact: ManaEvolutionArtifact): String
    fun activate(slotId: String): Boolean
    fun healthCheck(): Boolean
    fun rollback(slotId: String): Boolean
}

fun interface ManaEvolutionApprovalPort {
    fun approve(proposal: ManaEvolutionProposal): Boolean
}

/**
 * MANA can autonomously propose, patch, build, verify and stage its own changes.
 * Activation policy is explicit and every activated slot has a rollback path.
 */
class ManaEvolutionSupervisor(
    private val platform: ManaEvolutionPort,
    private val approval: ManaEvolutionApprovalPort,
    private val autoActivateLowRisk: Boolean = true
) {
    fun evolve(proposal: ManaEvolutionProposal): ManaEvolutionResult {
        var artifact: ManaEvolutionArtifact? = null
        var slot: String? = null
        var activationAttempted = false
        try {
            artifact = platform.createPatch(proposal)
            artifact = platform.build(artifact)
            val verification = platform.verify(artifact)
            if (!verification.passed || verification.checks.isEmpty()) {
                return ManaEvolutionResult(
                    proposal.id, ManaEvolutionState.FAILED, artifact,
                    detail = verification.detail ?: "Required verification did not pass."
                )
            }

            val approved = when (proposal.impact) {
                ManaEvolutionImpact.LOW_RISK -> autoActivateLowRisk || approval.approve(proposal)
                ManaEvolutionImpact.APP_CODE, ManaEvolutionImpact.SYSTEM_IMAGE -> approval.approve(proposal)
            }
            if (!approved) {
                return ManaEvolutionResult(
                    proposal.id, ManaEvolutionState.REJECTED, artifact,
                    detail = "Change was verified and built but activation was not approved."
                )
            }

            slot = platform.stage(artifact)
            require(slot.isNotBlank()) { "Platform returned an empty staged slot identifier." }
            // Mark before calling the adapter: activation may partially switch the slot and then throw.
            activationAttempted = true
            if (!platform.activate(slot)) {
                val restored = runCatching { platform.rollback(slot) }.getOrDefault(false)
                return ManaEvolutionResult(
                    proposal.id,
                    if (restored) ManaEvolutionState.ROLLED_BACK else ManaEvolutionState.ROLLBACK_FAILED,
                    artifact, slot, "Activation failed."
                )
            }
            if (!platform.healthCheck()) {
                val restored = runCatching { platform.rollback(slot) }.getOrDefault(false)
                return ManaEvolutionResult(
                    proposal.id,
                    if (restored) ManaEvolutionState.ROLLED_BACK else ManaEvolutionState.ROLLBACK_FAILED,
                    artifact, slot, "Post-activation health check failed."
                )
            }
            return ManaEvolutionResult(proposal.id, ManaEvolutionState.HEALTHY, artifact, slot)
        } catch (failure: Exception) {
            if (activationAttempted && slot != null) {
                val restored = runCatching { platform.rollback(slot) }.getOrDefault(false)
                return ManaEvolutionResult(
                    proposal.id,
                    if (restored) ManaEvolutionState.ROLLED_BACK else ManaEvolutionState.ROLLBACK_FAILED,
                    artifact, slot, failure.message ?: "Evolution failed during activation or health check."
                )
            }
            return ManaEvolutionResult(
                proposal.id, ManaEvolutionState.FAILED, artifact, slot,
                failure.message ?: failure::class.java.simpleName
            )
        }
    }
}
