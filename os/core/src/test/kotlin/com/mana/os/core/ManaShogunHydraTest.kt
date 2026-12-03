package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import java.time.Instant

class ManaShogunHydraTest {

    @Test fun parallelShogunExecutesOnlyOptedInToolsAndKeepsResultOrder() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "read-only", SecurityAction.READ)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "readonly.lookup"
            override val capability = capability
            override val parallelSafe = true
            override fun execute(input: String): String {
                Thread.sleep((3 - input.toInt()) * 10L)
                return "value-$input"
            }
        })
        val calls = (0..3).map { ManaHydraCall("readonly.lookup", "owner", it.toString(), DataSensitivity.PUBLIC) }
        val report = kotlinx.coroutines.runBlocking {
            ManaShogun(hydra).executeParallel(
                ShogunTask("parallel-1", "independent lookups", calls),
                ManaParallelWorkerPool(maxParallelism = 2)
            )
        }
        assertTrue(report.completed)
        assertEquals(listOf("value-0", "value-1", "value-2", "value-3"), report.results.map { it.output })
        assertEquals(4, security.auditSnapshot().size)
        assertTrue(security.auditSnapshot().all { it.effect == SecurityEffect.ALLOW })
    }

    @Test fun parallelShogunRejectsAnyToolNotExplicitlyMarkedSafe() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "read-only", SecurityAction.READ)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        var executions = 0
        hydra.register(object : ManaHydraTool {
            override val id = "readonly.lookup"
            override val capability = capability
            override val parallelSafe = true
            override fun execute(input: String): String { executions++; return input }
        })
        hydra.register(object : ManaHydraTool {
            override val id = "system.change"
            override val capability = capability
            override fun execute(input: String): String { executions++; return input }
        })
        val report = kotlinx.coroutines.runBlocking {
            ManaShogun(hydra).executeParallel(
                ShogunTask("parallel-2", "mixed safety", listOf(
                    ManaHydraCall("readonly.lookup", "owner", "a", DataSensitivity.PUBLIC),
                    ManaHydraCall("system.change", "owner", "b", DataSensitivity.PUBLIC)
                )),
                ManaParallelWorkerPool()
            )
        }
        assertFalse(report.completed)
        assertTrue(report.failure!!.contains("not declared parallel-safe"))
        assertEquals(0, executions)
    }


    @Test fun plannedIndependentSafeStepsRunInParallelAndAggregateById() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "read-only", SecurityAction.READ)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "readonly.lookup"
            override val capability = capability
            override val parallelSafe = true
            override fun execute(input: String): String {
                Thread.sleep(25L)
                return "result:$input"
            }
        })
        val plan = ShogunExecutionPlan("plan-1", "gather independent facts", listOf(
            ShogunPlannedCall("a", ManaHydraCall("readonly.lookup", "owner", "A", DataSensitivity.PUBLIC)),
            ShogunPlannedCall("b", ManaHydraCall("readonly.lookup", "owner", "B", DataSensitivity.PUBLIC)),
            ShogunPlannedCall("c", ManaHydraCall("readonly.lookup", "owner", "C", DataSensitivity.PUBLIC))
        ))
        val report = kotlinx.coroutines.runBlocking {
            ManaShogun(hydra).executePlan(plan, ManaParallelWorkerPool(maxParallelism = 2), 2)
        }
        assertTrue(report.completed)
        assertEquals(listOf("a", "b", "c"), report.completedSteps)
        assertEquals(listOf("result:A", "result:B", "result:C"), report.resultsByStep.values.map { it.output })
        assertEquals(3, security.auditSnapshot().size)
    }

    @Test fun plannedDependenciesRunOnlyAfterPrerequisitesComplete() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "read-only", SecurityAction.READ)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        val executionOrder = mutableListOf<String>()
        hydra.register(object : ManaHydraTool {
            override val id = "readonly.lookup"
            override val capability = capability
            override val parallelSafe = true
            override fun execute(input: String): String {
                synchronized(executionOrder) { executionOrder += input }
                return input
            }
        })
        val plan = ShogunExecutionPlan("plan-2", "dependent work", listOf(
            ShogunPlannedCall("first", ManaHydraCall("readonly.lookup", "owner", "first", DataSensitivity.PUBLIC)),
            ShogunPlannedCall("second", ManaHydraCall("readonly.lookup", "owner", "second", DataSensitivity.PUBLIC), listOf("first")),
            ShogunPlannedCall("third", ManaHydraCall("readonly.lookup", "owner", "third", DataSensitivity.PUBLIC), listOf("second"))
        ))
        val report = kotlinx.coroutines.runBlocking {
            ManaShogun(hydra).executePlan(plan, ManaParallelWorkerPool(), 2)
        }
        assertTrue(report.completed)
        assertEquals(listOf("first", "second", "third"), executionOrder)
    }

    @Test fun plannedUnsafeStepsAreSerializedEvenWhenIndependent() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "state.write", SecurityAction.WRITE)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        var active = 0
        var maxActive = 0
        hydra.register(object : ManaHydraTool {
            override val id = "state.update"
            override val capability = capability
            override fun execute(input: String): String {
                synchronized(this) { active++; maxActive = maxOf(maxActive, active) }
                Thread.sleep(15L)
                synchronized(this) { active-- }
                return input
            }
        })
        val plan = ShogunExecutionPlan("plan-3", "serialized updates", listOf(
            ShogunPlannedCall("one", ManaHydraCall("state.update", "owner", "1", DataSensitivity.PUBLIC)),
            ShogunPlannedCall("two", ManaHydraCall("state.update", "owner", "2", DataSensitivity.PUBLIC))
        ))
        val report = kotlinx.coroutines.runBlocking {
            ManaShogun(hydra).executePlan(plan, ManaParallelWorkerPool(), 2)
        }
        assertTrue(report.completed)
        assertEquals(1, maxActive)
    }

    @Test fun invalidCyclicPlanIsRejectedBeforeExecution() {
        var executions = 0
        val error = assertFailsWith<IllegalArgumentException> {
            ShogunExecutionPlan("plan-4", "cycle", listOf(
                ShogunPlannedCall("one", ManaHydraCall("readonly.lookup", "owner", "1"), listOf("two")),
                ShogunPlannedCall("two", ManaHydraCall("readonly.lookup", "owner", "2"), listOf("one"))
            ))
        }
        assertTrue(error.message!!.contains("Cyclic"))
        assertEquals(0, executions)
    }

    @Test fun registeredToolIsNotCallableWithoutExplicitGrant() {
        val security = ManaSecurityService()
        var executions = 0
        val tool = object : ManaHydraTool {
            override val id = "microworld.observe"
            override val capability = SecurityCapability("placeholder", "microworld", SecurityAction.WRITE)
            override fun execute(input: String): String { executions++; return "stored:$input" }
        }
        val hydra = ManaHydraRegistry(security)
        hydra.register(tool)
        val report = ManaShogun(hydra).execute(
            ShogunTask("task-1", "record observation", listOf(ManaHydraCall(tool.id, "owner", "evidence")))
        )
        assertFalse(report.completed)
        assertEquals(0, executions)
        assertEquals(SecurityEffect.DENY, security.auditSnapshot().single().effect)
    }

    @Test fun grantedCapabilityExecutesAndIsAudited() {
        val security = ManaSecurityService()
        val grantedCapability = SecurityCapability("owner", "microworld", SecurityAction.WRITE)
        security.grant(SecurityGrant(grantedCapability))
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "microworld.observe"
            override val capability = grantedCapability
            override fun execute(input: String) = "saved:$input"
        })
        val report = ManaShogun(hydra).execute(
            ShogunTask("task-2", "record observation", listOf(ManaHydraCall("microworld.observe", "owner", "signal")))
        )
        assertTrue(report.completed)
        assertEquals("saved:signal", report.results.single().output)
        assertEquals(SecurityEffect.ALLOW, security.auditSnapshot().single().effect)
    }

    @Test fun sensitiveNetworkActionRemainsDeniedEvenWithGrant() {
        val security = ManaSecurityService()
        val capability = SecurityCapability("owner", "cloud", SecurityAction.NETWORK)
        security.grant(SecurityGrant(capability))
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "cloud.send"
            override val capability = capability
            override fun execute(input: String) = "should-not-run"
        })
        val report = ManaShogun(hydra).execute(
            ShogunTask("task-3", "send secret", listOf(ManaHydraCall("cloud.send", "owner", "secret", DataSensitivity.SECRET)))
        )
        assertFalse(report.completed)
        assertTrue(report.results.isEmpty())
    }

    @Test fun taskStopsAfterFirstDeniedStep() {
        val security = ManaSecurityService()
        val allowed = SecurityCapability("owner", "local", SecurityAction.READ)
        security.grant(SecurityGrant(allowed))
        val hydra = ManaHydraRegistry(security)
        var calls = 0
        hydra.register(object : ManaHydraTool {
            override val id = "local.read"
            override val capability = allowed
            override fun execute(input: String): String { calls++; return "ok" }
        })
        hydra.register(object : ManaHydraTool {
            override val id = "system.delete"
            override val capability = SecurityCapability("owner", "system", SecurityAction.DELETE)
            override fun execute(input: String): String { calls++; return "deleted" }
        })
        val report = ManaShogun(hydra).execute(
            ShogunTask("task-4", "read then delete", listOf(
                ManaHydraCall("local.read", "owner", "x"),
                ManaHydraCall("system.delete", "owner", "y")
            ))
        )
        assertFalse(report.completed)
        assertEquals(1, calls)
        assertEquals(1, report.results.size)
    }
}
