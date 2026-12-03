package com.mana.os.core

import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ShogunPlanApprovalGateTest {
    private fun plan(input: String = "read"): ShogunExecutionPlan = ShogunExecutionPlan(
        id = "plan-1",
        objective = "Inspect MANA status",
        steps = listOf(
            ShogunPlannedCall(
                id = "step-1",
                call = ManaHydraCall(
                    toolId = "system.status",
                    principal = "owner",
                    input = input,
                    sensitivity = DataSensitivity.PUBLIC
                )
            )
        )
    )

    @Test
    fun approvalIsOneTimeAndReturnsExactPlan() {
        val gate = ShogunPlanApprovalGate()
        val now = Instant.parse("2026-12-03T08:00:00Z")
        val request = gate.prepare(plan(), now)

        assertEquals("plan-1", request.planId)
        assertEquals("system.status", request.steps.single().toolId)
        assertEquals("owner", request.steps.single().principal)
        assertEquals("read", request.steps.single().input)
        assertEquals("PUBLIC", request.steps.single().sensitivity)
        assertEquals(plan(), gate.approveAndConsume(request.approvalId, true, now.plusSeconds(1)))
        assertThrows(SecurityException::class.java) {
            gate.approveAndConsume(request.approvalId, true, now.plusSeconds(2))
        }
    }

    @Test
    fun declinedApprovalIsConsumedAndCannotBeReplayed() {
        val gate = ShogunPlanApprovalGate()
        val request = gate.prepare(plan())
        assertThrows(SecurityException::class.java) {
            gate.approveAndConsume(request.approvalId, false)
        }
        assertThrows(SecurityException::class.java) {
            gate.approveAndConsume(request.approvalId, true)
        }
    }

    @Test
    fun expiredApprovalIsRejected() {
        val gate = ShogunPlanApprovalGate(Duration.ofMinutes(1))
        val now = Instant.parse("2026-12-03T08:00:00Z")
        val request = gate.prepare(plan(), now)
        assertThrows(SecurityException::class.java) {
            gate.approveAndConsume(request.approvalId, true, now.plusSeconds(60))
        }
    }

    @Test
    fun pendingApprovalsExpireAndAreBoundedByConfiguredTtl() {
        val gate = ShogunPlanApprovalGate(Duration.ofMinutes(1))
        val now = Instant.parse("2026-12-03T08:00:00Z")
        gate.prepare(plan(), now)
        assertEquals(1, gate.pendingCount(now.plusSeconds(59)))
        assertEquals(0, gate.pendingCount(now.plusSeconds(60)))
        assertThrows(IllegalArgumentException::class.java) {
            ShogunPlanApprovalGate(Duration.ofMinutes(16))
        }
    }
    @Test
    fun pendingApprovalQueueHasAHardLimit() {
        val gate = ShogunPlanApprovalGate()
        repeat(ShogunPlanApprovalGate.MAX_PENDING) { gate.prepare(plan()) }
        assertThrows(IllegalStateException::class.java) { gate.prepare(plan()) }
    }

}
