package com.mana.brain

import java.security.MessageDigest

/**
 * One-time, owner-confirmed authorization for a specific reviewed proposal and base commit.
 * This gate does not apply patches; it only decides whether a downstream, separately
 * implemented applier may proceed with this exact proposal. Replay protection is
 * process-local; a persistent owner approval ledger is still required for durable use.
 */
data class EngineeringApplyApproval(
    val approvalId: String,
    val proposalSha256: String,
    val baseCommitSha: String,
    val approvedAtEpochMillis: Long,
    val ownerConfirmed: Boolean
)

data class EngineeringApplyPermit(
    val approvalId: String,
    val proposalSha256: String,
    val baseCommitSha: String,
    val changedPaths: Set<String>
)

class EngineeringApplyApprovalGate(
    private val approvalLifetimeMillis: Long = DEFAULT_APPROVAL_LIFETIME_MILLIS
) {
    private val consumedApprovalIds = mutableSetOf<String>()

    init {
        require(approvalLifetimeMillis in 1_000L..MAX_APPROVAL_LIFETIME_MILLIS)
    }

    @Synchronized
    fun consume(
        proposal: EngineeringProposal,
        approval: EngineeringApplyApproval,
        currentHeadSha: String,
        nowEpochMillis: Long
    ): EngineeringApplyPermit {
        require(proposal.status == EngineeringProposalStatus.REVIEW_REQUIRED) {
            "Only a proposal awaiting owner review can be approved."
        }
        require(approval.ownerConfirmed) { "Explicit owner confirmation is required." }
        require(approval.approvalId.matches(Regex("[A-Za-z0-9._-]{16,128}"))) {
            "Approval identifier is invalid."
        }
        require(approval.baseCommitSha.matches(Regex("[a-fA-F0-9]{40}"))) {
            "Approval must be bound to a full base commit SHA."
        }
        require(currentHeadSha.equals(approval.baseCommitSha, ignoreCase = true)) {
            "Repository HEAD changed after review; reload sources and create a new proposal."
        }
        require(approval.proposalSha256 == sha256(proposal.unifiedDiff)) {
            "Approved proposal content does not match the reviewed diff."
        }
        require(approval.approvedAtEpochMillis > 0L && nowEpochMillis > 0L) {
            "Approval timestamps must be valid positive epoch values."
        }
        require(approval.approvedAtEpochMillis <= nowEpochMillis) {
            "Approval timestamp is in the future."
        }
        require(nowEpochMillis - approval.approvedAtEpochMillis <= approvalLifetimeMillis) {
            "Approval expired; review and approve the proposal again."
        }
        val validatedPaths = EngineeringPatchPolicy.validate(proposal.unifiedDiff).changedPaths
        require(validatedPaths == proposal.changedPaths) {
            "Proposal path metadata does not match the reviewed diff."
        }
        require(consumedApprovalIds.add(approval.approvalId)) {
            "This approval has already been consumed."
        }
        return EngineeringApplyPermit(
            approval.approvalId,
            approval.proposalSha256,
            approval.baseCommitSha,
            validatedPaths
        )
    }

    companion object {
        const val DEFAULT_APPROVAL_LIFETIME_MILLIS = 15 * 60 * 1000L
        const val MAX_APPROVAL_LIFETIME_MILLIS = 60 * 60 * 1000L

        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
