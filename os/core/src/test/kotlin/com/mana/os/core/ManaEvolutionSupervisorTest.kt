package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaEvolutionSupervisorTest {
    private class FakePlatform(
        var buildOk: Boolean = true,
        var verifyOk: Boolean = true,
        var activateOk: Boolean = true,
        var activateThrows: Boolean = false,
        var healthOk: Boolean = true,
        var rollbackOk: Boolean = true,
        var rollbackThrows: Boolean = false
    ) : ManaEvolutionPort {
        val events = mutableListOf<String>()
        override fun createPatch(proposal: ManaEvolutionProposal): ManaEvolutionArtifact {
            events += "patch"
            return ManaEvolutionArtifact("patch-1", proposal.baseRevision)
        }
        override fun build(artifact: ManaEvolutionArtifact): ManaEvolutionArtifact {
            events += "build"
            check(buildOk) { "build failed" }
            return artifact.copy(revision = "built-revision")
        }
        override fun verify(artifact: ManaEvolutionArtifact): ManaEvolutionVerification {
            events += "verify"
            return ManaEvolutionVerification(verifyOk, if (verifyOk) listOf("unit", "integrity") else emptyList(), "verification failed")
        }
        override fun stage(artifact: ManaEvolutionArtifact): String {
            events += "stage"
            return "inactive-slot"
        }
        override fun activate(slotId: String): Boolean {
            events += "activate"
            if (activateThrows) error("activation adapter failed after switching")
            return activateOk
        }
        override fun healthCheck(): Boolean {
            events += "health"
            return healthOk
        }
        override fun rollback(slotId: String): Boolean {
            events += "rollback"
            if (rollbackThrows) error("rollback adapter failed")
            return rollbackOk
        }
    }

    private fun proposal(impact: ManaEvolutionImpact) = ManaEvolutionProposal(
        id = "evolution-1",
        target = "mana-engine",
        baseRevision = "rev-10",
        summary = "Improve local task planning",
        impact = impact
    )

    @Test
    fun lowRiskChangeBuildsVerifiesStagesAndActivatesWithoutApproval() {
        val platform = FakePlatform()
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { false })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.LOW_RISK))

        assertEquals(ManaEvolutionState.HEALTHY, result.state)
        assertEquals(listOf("patch", "build", "verify", "stage", "activate", "health"), platform.events)
    }

    @Test
    fun systemImageChangeRequiresExplicitApprovalBeforeStaging() {
        val platform = FakePlatform()
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { false })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.SYSTEM_IMAGE))

        assertEquals(ManaEvolutionState.REJECTED, result.state)
        assertFalse(platform.events.contains("stage"))
        assertFalse(platform.events.contains("activate"))
    }

    @Test
    fun failedPostActivationHealthCheckRollsBack() {
        val platform = FakePlatform(healthOk = false)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLED_BACK, result.state)
        assertTrue(platform.events.contains("rollback"))
    }

    @Test
    fun failedRollbackIsReportedRatherThanClaimedSuccessful() {
        val platform = FakePlatform(activateOk = false, rollbackOk = false)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLBACK_FAILED, result.state)
        assertEquals("Activation failed.", result.detail)
    }

    @Test
    fun failedVerificationNeverStagesOrActivates() {
        val platform = FakePlatform(verifyOk = false)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.LOW_RISK))

        assertEquals(ManaEvolutionState.FAILED, result.state)
        assertFalse(platform.events.contains("stage"))
        assertFalse(platform.events.contains("activate"))
    }

    @Test
    fun rollbackExceptionIsReportedAsRollbackFailed() {
        val platform = FakePlatform(activateOk = false, rollbackThrows = true)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLBACK_FAILED, result.state)
        assertTrue(platform.events.contains("rollback"))
    }

    @Test
    fun postActivationRollbackExceptionIsReportedAsRollbackFailed() {
        val platform = FakePlatform(healthOk = false, rollbackThrows = true)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLBACK_FAILED, result.state)
        assertTrue(platform.events.contains("rollback"))
    }

    @Test
    fun activationExceptionAttemptsRollbackBecauseSlotMayHavePartiallySwitched() {
        val platform = FakePlatform(activateThrows = true)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLED_BACK, result.state)
        assertTrue(platform.events.contains("rollback"))
    }

    @Test
    fun activationExceptionWithRollbackFailureIsReportedAccurately() {
        val platform = FakePlatform(activateThrows = true, rollbackThrows = true)
        val supervisor = ManaEvolutionSupervisor(platform, ManaEvolutionApprovalPort { true })
        val result = supervisor.evolve(proposal(ManaEvolutionImpact.APP_CODE))

        assertEquals(ManaEvolutionState.ROLLBACK_FAILED, result.state)
        assertTrue(platform.events.contains("rollback"))
    }
}
