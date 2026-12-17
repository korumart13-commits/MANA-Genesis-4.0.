package com.mana.os.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ManaAutonomyPolicyTest {
    @Test
    fun autonomousSandboxAllowsAllSimulatedActions() {
        ManaActionRisk.entries.forEach { risk ->
            assertEquals(
                ManaActionDecision.ALLOW,
                ManaAutonomyPolicy.decide(
                    ManaAutonomyMode.AUTONOMOUS_SANDBOX,
                    ManaExecutionEnvironment.ISOLATED_SANDBOX,
                    risk
                )
            )
        }
    }

    @Test
    fun readOnlySandboxAllowsOnlyObservation() {
        assertEquals(
            ManaActionDecision.ALLOW,
            ManaAutonomyPolicy.decide(
                ManaAutonomyMode.READ_ONLY,
                ManaExecutionEnvironment.ISOLATED_SANDBOX,
                ManaActionRisk.OBSERVE
            )
        )
        assertEquals(
            ManaActionDecision.DENY,
            ManaAutonomyPolicy.decide(
                ManaAutonomyMode.READ_ONLY,
                ManaExecutionEnvironment.ISOLATED_SANDBOX,
                ManaActionRisk.MODIFY_SANDBOX
            )
        )
    }

    @Test
    fun sandboxModeNeverGrantsRealDeviceMutations() {
        listOf(
            ManaActionRisk.MODIFY_DEVICE,
            ManaActionRisk.PRIVILEGED_DEVICE,
            ManaActionRisk.EXTERNAL_SIDE_EFFECT
        ).forEach { risk ->
            assertEquals(
                ManaActionDecision.DENY,
                ManaAutonomyPolicy.decide(
                    ManaAutonomyMode.AUTONOMOUS_SANDBOX,
                    ManaExecutionEnvironment.REAL_DEVICE,
                    risk
                )
            )
        }
    }

    @Test
    fun assistedDeviceRequiresApprovalForMutations() {
        assertEquals(
            ManaActionDecision.ALLOW,
            ManaAutonomyPolicy.decide(
                ManaAutonomyMode.ASSISTED_DEVICE,
                ManaExecutionEnvironment.REAL_DEVICE,
                ManaActionRisk.OBSERVE
            )
        )
        assertEquals(
            ManaActionDecision.REQUIRE_OWNER_APPROVAL,
            ManaAutonomyPolicy.decide(
                ManaAutonomyMode.ASSISTED_DEVICE,
                ManaExecutionEnvironment.REAL_DEVICE,
                ManaActionRisk.MODIFY_DEVICE
            )
        )
    }
}
