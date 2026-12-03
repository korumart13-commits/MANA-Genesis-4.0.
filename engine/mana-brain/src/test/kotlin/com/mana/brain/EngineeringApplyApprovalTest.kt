package com.mana.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class EngineeringApplyApprovalTest {
    private val diff = "diff --git a/docs/MANA.md b/docs/MANA.md\n--- a/docs/MANA.md\n+++ b/docs/MANA.md\n@@ -1 +1,2 @@\n old\n+new"
    private val baseSha = "0123456789abcdef0123456789abcdef01234567"

    private fun proposal(diffText: String = diff) = EngineeringProposal(
        taskId = "task-approval-test",
        providerId = "test-provider",
        summary = "Reviewed documentation update",
        unifiedDiff = diffText,
        testPlan = listOf("Run JVM tests"),
        riskNotes = listOf("Documentation-only"),
        changedPaths = setOf("docs/MANA.md"),
        status = EngineeringProposalStatus.REVIEW_REQUIRED
    )

    private fun approval(
        diffText: String = diff,
        base: String = baseSha,
        approvedAt: Long = 10_000L,
        ownerConfirmed: Boolean = true,
        id: String = "approval-id-000001"
    ) = EngineeringApplyApproval(
        approvalId = id,
        proposalSha256 = EngineeringApplyApprovalGate.sha256(diffText),
        baseCommitSha = base,
        approvedAtEpochMillis = approvedAt,
        ownerConfirmed = ownerConfirmed
    )

    @Test fun permitsExactOwnerApprovedDiffAgainstUnchangedHeadOnce() {
        val gate = EngineeringApplyApprovalGate()
        val permit = gate.consume(proposal(), approval(), baseSha, nowEpochMillis = 11_000L)
        assertEquals("approval-id-000001", permit.approvalId)
        assertEquals(baseSha, permit.baseCommitSha)
        assertEquals(setOf("docs/MANA.md"), permit.changedPaths)
        assertFailsWith<IllegalArgumentException> {
            gate.consume(proposal(), approval(), baseSha, nowEpochMillis = 11_000L)
        }
    }

    @Test fun rejectsMissingOwnerConfirmation() {
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                proposal(), approval(ownerConfirmed = false), baseSha, nowEpochMillis = 11_000L
            )
        }
    }

    @Test fun rejectsChangedRepositoryHead() {
        val changedHead = "abcdef0123456789abcdef0123456789abcdef01"
        assertNotEquals(baseSha, changedHead)
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                proposal(), approval(), changedHead, nowEpochMillis = 11_000L
            )
        }
    }

    @Test fun rejectsModifiedProposalAfterApproval() {
        val altered = proposal(diff + "\n+unreviewed")
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                altered, approval(), baseSha, nowEpochMillis = 11_000L
            )
        }
    }

    @Test fun rejectsExpiredAndFutureApprovals() {
        val gate = EngineeringApplyApprovalGate()
        assertFailsWith<IllegalArgumentException> {
            gate.consume(proposal(), approval(approvedAt = 1L), baseSha, nowEpochMillis = 1L + 900_001L)
        }
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                proposal(), approval(approvedAt = 20_000L), baseSha, nowEpochMillis = 19_000L
            )
        }
    }

    @Test fun rejectsForgedChangedPathMetadata() {
        val forged = proposal().copy(changedPaths = setOf("launcher/app/src/main/java/Injected.kt"))
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                forged, approval(), baseSha, nowEpochMillis = 11_000L
            )
        }
    }

    @Test fun rejectsInvalidEpochTimestamps() {
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                proposal(), approval(approvedAt = -1L), baseSha, nowEpochMillis = 11_000L
            )
        }
    }

    @Test fun rejectsNonReviewableProposal() {
        val rejected = proposal().copy(status = EngineeringProposalStatus.REJECTED)
        assertFailsWith<IllegalArgumentException> {
            EngineeringApplyApprovalGate().consume(
                rejected, approval(), baseSha, nowEpochMillis = 11_000L
            )
        }
    }
}
