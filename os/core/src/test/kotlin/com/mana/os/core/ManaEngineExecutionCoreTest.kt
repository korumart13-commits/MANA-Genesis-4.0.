package com.mana.os.core

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaEngineExecutionCoreTest {
    private val now = Instant.parse("2026-12-09T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    private data class Fixture(
        val security: ManaSecurityService,
        val hydra: ManaHydraRegistry,
        val shogun: ManaShogun,
        val calls: MutableList<String>
    )

    private fun fixture(): Fixture {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        return Fixture(security, hydra, ManaShogun(hydra), mutableListOf())
    }

    private fun registerReadTool(
        fixture: Fixture,
        toolId: String = "local.read",
        resource: String = "local"
    ) {
        fixture.hydra.register(object : ManaHydraTool {
            override val id = toolId
            override val capability = SecurityCapability("template", resource, SecurityAction.READ)
            override fun execute(input: String): String {
                fixture.calls += input
                return "read:$input"
            }
        })
    }

    private fun grantRead(fixture: Fixture, resource: String = "local") {
        fixture.security.grant(
            SecurityGrant(SecurityCapability("owner", resource, SecurityAction.READ))
        )
    }

    private fun request() = ManaTaskPlanningRequest(
        id = "goal-1",
        objective = "Read local information",
        principal = "owner"
    )

    private fun engine(
        fixture: Fixture,
        approval: ManaActionApprovalPort = ManaDenyAllActionApprovals,
        plan: suspend (ManaTaskPlanningRequest, List<String>) -> ManaExecutionPlan
    ) = ManaEngineExecutionCore(
        shogun = fixture.shogun,
        planner = ManaTaskPlanner(plan),
        approvalPort = approval,
        clock = clock
    )

    @Test
    fun executesActionsInDependencyOrderAndReportsSuccess() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction("step.second", "local.read", "owner", "second", dependsOn = setOf("step.first")),
                    ManaPlannedAction("step.first", "local.read", "owner", "first")
                )
            )
        }

        val report = runBlocking { planner.execute(request()) }

        assertTrue(report.completed)
        assertEquals(listOf("first", "second"), f.calls)
        assertEquals(
            listOf("step.first", "step.second"),
            report.actionResults.map { it.actionId }
        )
        assertEquals(listOf(ManaPlannedActionState.SUCCEEDED, ManaPlannedActionState.SUCCEEDED),
            report.actionResults.map { it.state })
        assertEquals(now, report.finishedAt)
    }

    @Test
    fun rejectsUnregisteredCapabilityBeforeAnyToolExecutes() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(ManaPlannedAction("step.unknown", "system.unregistered", "owner", "x"))
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(request()) } }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun ownerApprovalDefaultsToDenyAndBlocksHighImpactAction() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction(
                        "step.confirmed",
                        "local.read",
                        "owner",
                        "do-not-run",
                        requiresOwnerApproval = true
                    )
                )
            )
        }

        val report = runBlocking { planner.execute(request()) }

        assertFalse(report.completed)
        assertEquals(ManaPlannedActionState.BLOCKED, report.actionResults.single().state)
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun independentActionsContinueWhenOneCapabilityIsDeniedAndDependentStepsSkip() {
        val f = fixture()
        registerReadTool(f, toolId = "local.read")
        registerReadTool(f, toolId = "archive.read", resource = "archive")
        grantRead(f, resource = "archive")
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction("step.denied", "local.read", "owner", "denied"),
                    ManaPlannedAction("step.dependent", "archive.read", "owner", "should-skip", dependsOn = setOf("step.denied")),
                    ManaPlannedAction("step.independent", "archive.read", "owner", "independent")
                )
            )
        }

        val report = runBlocking { planner.execute(request()) }

        assertFalse(report.completed)
        assertEquals(
            listOf(
                ManaPlannedActionState.BLOCKED,
                ManaPlannedActionState.SUCCEEDED,
                ManaPlannedActionState.SKIPPED
            ),
            report.actionResults.map { it.state }
        )
        assertEquals(listOf("independent"), f.calls)
    }

    @Test
    fun rejectsDependencyCyclesBeforeExecutingAnything() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction("step.a", "local.read", "owner", "a", dependsOn = setOf("step.b")),
                    ManaPlannedAction("step.b", "local.read", "owner", "b", dependsOn = setOf("step.a"))
                )
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(request()) } }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun hydraGrantIsRequiredEvenWhenPlannerAndOwnerApprovalAllowAction() {
        val f = fixture()
        registerReadTool(f)
        val planner = engine(
            f,
            plan = { request, _ ->
                ManaExecutionPlan(
                    request.id,
                    request.objective,
                    listOf(
                        ManaPlannedAction(
                            "step.read",
                            "local.read",
                            "owner",
                            "not-authorized",
                            requiresOwnerApproval = true
                        )
                    )
                )
            },
            approval = ManaActionApprovalPort { true }
        )

        val report = runBlocking { planner.execute(request()) }

        assertFalse(report.completed)
        assertEquals(ManaPlannedActionState.BLOCKED, report.actionResults.single().state)
        assertTrue(f.calls.isEmpty())
    }



    @Test
    fun rejectsMissingDependencyBeforeExecutingAnything() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction(
                        "step.read",
                        "local.read",
                        "owner",
                        "x",
                        dependsOn = setOf("step.not-present")
                    )
                )
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(request()) } }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun trustedHighImpactActionRunsOnlyAfterOwnerApprovalAndHydraGrant() {
        val f = fixture()
        f.hydra.register(object : ManaHydraTool {
            override val id = "system.write"
            override val capability = SecurityCapability("template", "system", SecurityAction.WRITE)
            override val requiresOwnerApproval = true
            override fun execute(input: String): String {
                f.calls += input
                return "written:$input"
            }
        })
        f.security.grant(
            SecurityGrant(SecurityCapability("owner", "system", SecurityAction.WRITE))
        )
        val planner = engine(
            f,
            plan = { request, _ ->
                ManaExecutionPlan(
                    request.id,
                    request.objective,
                    listOf(ManaPlannedAction("step.write", "system.write", "owner", "authorized"))
                )
            },
            approval = ManaActionApprovalPort { true }
        )

        val report = runBlocking { planner.execute(request()) }

        assertTrue(report.completed)
        assertEquals(listOf("authorized"), f.calls)
    }


    @Test
    fun networkCapabilityRequiresFreshApprovalByDefault() {
        val f = fixture()
        f.hydra.register(object : ManaHydraTool {
            override val id = "cloud.request"
            override val capability = SecurityCapability("template", "cloud", SecurityAction.NETWORK)
            override fun execute(input: String): String {
                f.calls += input
                return "sent:$input"
            }
        })
        f.security.grant(
            SecurityGrant(SecurityCapability("owner", "cloud", SecurityAction.NETWORK))
        )
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(ManaPlannedAction("step.network", "cloud.request", "owner", "private-data"))
            )
        }

        val report = runBlocking { planner.execute(request()) }

        assertFalse(report.completed)
        assertEquals(ManaPlannedActionState.BLOCKED, report.actionResults.single().state)
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun plannerCannotForgeAuthenticatedCallerIdentity() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(ManaPlannedAction("step.read", "local.read", "admin", "spoofed"))
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(request()) } }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun plannerCannotDowngradeRequestSensitivity() {
        val f = fixture()
        registerReadTool(f)
        grantRead(f)
        val sensitiveRequest = request().copy(sensitivity = DataSensitivity.SENSITIVE)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(ManaPlannedAction("step.read", "local.read", "owner", "downgraded"))
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(sensitiveRequest) } }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun trustedHydraToolMetadataRequiresApprovalEvenWhenPlanOmitsIt() {
        val f = fixture()
        f.hydra.register(object : ManaHydraTool {
            override val id = "system.write"
            override val capability = SecurityCapability("template", "system", SecurityAction.WRITE)
            override val requiresOwnerApproval = true
            override fun execute(input: String): String {
                f.calls += input
                return "written:$input"
            }
        })
        f.security.grant(
            SecurityGrant(SecurityCapability("owner", "system", SecurityAction.WRITE))
        )
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                request.id,
                request.objective,
                listOf(
                    ManaPlannedAction(
                        "step.write",
                        "system.write",
                        "owner",
                        "must-confirm",
                        requiresOwnerApproval = false
                    )
                )
            )
        }

        val report = runBlocking { planner.execute(request()) }

        assertFalse(report.completed)
        assertEquals(ManaPlannedActionState.BLOCKED, report.actionResults.single().state)
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun directExecutionMetadataAllowsOnlyStrictlyReadOnlyCapabilities() {
        val f = fixture()
        registerReadTool(f, toolId = "local.read")
        f.hydra.register(object : ManaHydraTool {
            override val id = "system.write"
            override val capability = SecurityCapability("template", "system", SecurityAction.WRITE)
            override val requiresOwnerApproval = true
            override fun execute(input: String): String = "written"
        })

        assertTrue(f.hydra.isReadOnlyCapability("local.read"))
        assertFalse(f.hydra.isReadOnlyCapability("system.write"))
        assertFailsWith<IllegalStateException> {
            f.hydra.isReadOnlyCapability("system.missing")
        }
    }

    @Test
    fun plannerCannotChangeRequestIdentityOrObjective() {
        val f = fixture()
        registerReadTool(f)
        val planner = engine(f) { request, _ ->
            ManaExecutionPlan(
                id = "another-request",
                objective = request.objective,
                actions = listOf(ManaPlannedAction("step.read", "local.read", "owner", "x"))
            )
        }

        assertFailsWith<IllegalArgumentException> { runBlocking { planner.execute(request()) } }
        assertTrue(f.calls.isEmpty())
    }
}
