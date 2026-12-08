package com.mana.os.core

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ManaEngineRuntimeTest {
    private class FakeReasoner : ManaReasoningPort {
        var lastRequest: ManaReasoningRequest? = null
        override suspend fun respond(request: ManaReasoningRequest): ManaReasoningResult {
            lastRequest = request
            return ManaReasoningResult("ответ", "local-test", true)
        }
    }

    private class MemoryStore : ManaMemoryStore {
        private var values = emptyList<ManaMemoryItem>()
        override fun readAll() = values
        override fun writeAll(items: List<ManaMemoryItem>) { values = items.toList() }
    }

    private class WorldStore : MicroworldStore {
        private var value = MicroworldSnapshot()
        override fun load() = value
        override fun save(snapshot: MicroworldSnapshot) { value = snapshot }
    }

    private data class Fixture(
        val engine: ManaEngineRuntime,
        val memory: ManaMemoryService,
        val worldStore: WorldStore,
        val security: ManaSecurityService,
        val hydra: ManaHydraRegistry
    )

    private fun <T> runSuspend(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(value: Result<T>) { result = value }
        })
        return result?.getOrThrow() ?: error("Suspending test operation did not complete synchronously")
    }

    private fun fixture(
        reasoner: ManaReasoningPort,
        resourceGovernor: ManaEngineResourceGovernor? = null
    ): Fixture {
        val system = ManaSystemCore(DeviceFacts("RMX5566RU", "bengal", 36, "5.15.197", "arm64-v8a"))
        system.register(object : ManaSystemModule {
            override val id = "engine.memory"
            override fun start(context: ManaSystemContext) { context.services["memory"] = true }
        })
        val memory = ManaMemoryService(MemoryStore())
        val worldStore = WorldStore()
        val world = ManaMicroworldService(worldStore)
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val shogun = ManaShogun(hydra)
        val engine = ManaEngineRuntime(
            system = system,
            reasoning = reasoner,
            memory = memory,
            microworld = world,
            shogun = shogun,
            clock = Clock.fixed(Instant.parse("2026-11-26T20:00:00Z"), ZoneOffset.UTC),
            resourceGovernor = resourceGovernor
        )
        return Fixture(engine, memory, worldStore, security, hydra)
    }

    @Test fun startsSystemAndExposesReadyHealth() {
        val fixture = fixture(FakeReasoner())
        val health = fixture.engine.start()
        assertEquals(ManaEngineState.READY, health.state)
        assertEquals(BootPhase.READY, health.systemPhase)
    }

    @Test fun personalMemoryRequiresRequestOptIn() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner)
        fixture.memory.remember("preference", "люблю синий цвет", DataSensitivity.PERSONAL)
        fixture.memory.remember("private", "секретный пароль не хранить в промпте", DataSensitivity.SECRET)
        fixture.engine.start()

        val withoutOptIn = runSuspend { fixture.engine.think(ManaEngineRequest("Что я предпочитаю?")) }
        assertEquals(0, withoutOptIn.memoryItemsUsed)
        assertFalse(reasoner.lastRequest!!.prompt.contains("люблю синий цвет"))

        val withOptIn = runSuspend {
            fixture.engine.think(ManaEngineRequest("Что я предпочитаю?", includePersonalMemory = true))
        }
        assertEquals(1, withOptIn.memoryItemsUsed)
        assertTrue(reasoner.lastRequest!!.prompt.contains("люблю синий цвет"))
        assertFalse(reasoner.lastRequest!!.prompt.contains("секретный пароль"))
    }

    @Test fun personalMemoryDoesNotReachCloudWithoutSeparateConsent() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner)
        fixture.memory.remember("preference", "личное предпочтение", DataSensitivity.PERSONAL)
        fixture.engine.start()
        runSuspend {
            fixture.engine.think(ManaEngineRequest(
                "вопрос", allowCloud = true, includePersonalMemory = true
            ))
        }
        assertFalse(reasoner.lastRequest!!.prompt.contains("личное предпочтение"))
        assertTrue(reasoner.lastRequest!!.allowCloud)
    }

    @Test fun personalMemoryMayReachCloudOnlyWithSeparateExplicitConsent() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner)
        fixture.memory.remember("preference", "разрешённая личная заметка", DataSensitivity.PERSONAL)
        fixture.engine.start()
        runSuspend {
            fixture.engine.think(ManaEngineRequest(
                "вопрос",
                allowCloud = true,
                includePersonalMemory = true,
                allowPersonalMemoryToCloud = true
            ))
        }
        assertTrue(reasoner.lastRequest!!.allowCloud)
        assertTrue(reasoner.lastRequest!!.prompt.contains("разрешённая личная заметка"))
    }

    @Test fun sensitiveRequestsCannotUseCloudEvenWhenCallerRequestsIt() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner)
        fixture.engine.start()
        runSuspend {
            fixture.engine.think(ManaEngineRequest("личный вопрос", allowCloud = true, sensitive = true))
        }
        assertFalse(reasoner.lastRequest!!.allowCloud)
        assertTrue(reasoner.lastRequest!!.sensitive)
    }




    @Test fun executeGoalDefaultsToMANAOwnedLocalModelPlanner() {
        var captured: ManaReasoningRequest? = null
        val reasoner = object : ManaReasoningPort {
            override suspend fun respond(request: ManaReasoningRequest): ManaReasoningResult {
                captured = request
                return ManaReasoningResult(
                    """{"schemaVersion":1,"actions":[{"id":"step.read","toolId":"microworld.read","input":"today","dependsOn":[],"requestApproval":false}]}""",
                    "local-test",
                    true
                )
            }
        }
        val fixture = fixture(reasoner)
        val granted = SecurityCapability("owner", "microworld", SecurityAction.READ)
        fixture.security.grant(SecurityGrant(granted))
        var executed = false
        fixture.hydra.register(object : ManaHydraTool {
            override val id = "microworld.read"
            override val capability = granted.copy(principal = "template")
            override fun execute(input: String): String {
                executed = true
                return "read:$input"
            }
        })
        fixture.engine.start()

        val report = runSuspend {
            fixture.engine.executeGoal(
                ManaTaskPlanningRequest(
                    id = "local-model-goal",
                    objective = "Read the local status",
                    principal = "owner"
                )
            )
        }

        assertTrue(report.completed)
        assertTrue(executed)
        assertNotNull(captured)
        assertFalse(captured!!.allowCloud)
        assertEquals("read:today", report.actionResults.single().result?.output)
    }

    @Test fun resourceGovernorIsExposedOnlyAfterEngineStartup() {
        val fixedNow = Instant.parse("2026-11-26T20:00:00Z")
        val governor = ManaEngineResourceGovernor(
            snapshotProvider = ManaResourceSnapshotProvider {
                ManaResourceSnapshot(
                    totalMemoryBytes = 8L * 1024L * 1024L * 1024L,
                    availableMemoryBytes = 6L * 1024L * 1024L * 1024L,
                    cpuCoreCount = 8,
                    batteryPercent = 80,
                    isCharging = true,
                    thermalSeverity = ManaThermalSeverity.NONE,
                    supportedAccelerators = setOf("adreno"),
                    capturedAt = fixedNow
                )
            },
            clock = Clock.fixed(fixedNow, ZoneOffset.UTC)
        )
        val fixture = fixture(FakeReasoner(), governor)
        val demand = ManaInferenceDemand(
            modelWeightsBytes = 1L * 1024L * 1024L * 1024L,
            modelAlreadyLoaded = false,
            bytesPerCachedToken = 128L * 1024L,
            requestedContextTokens = 2_048,
            requestedOutputTokens = 256,
            requestedAccelerator = "adreno"
        )

        assertFailsWith<IllegalStateException> {
            fixture.engine.evaluateResources(demand)
        }
        fixture.engine.start()
        val budget = fixture.engine.evaluateResources(demand)

        assertTrue(budget.allowed)
        assertEquals(2_048, budget.contextTokens)
        assertEquals("adreno", budget.accelerator)
    }

    @Test fun executeGoalUsesMANAPlannerAndHydraAfterEngineStartup() {
        val fixture = fixture(FakeReasoner())
        val grantedCapability = SecurityCapability("owner", "microworld", SecurityAction.WRITE)
        fixture.security.grant(SecurityGrant(grantedCapability))
        var executions = 0
        fixture.hydra.register(object : ManaHydraTool {
            override val id = "microworld.observe"
            override val capability = grantedCapability.copy(principal = "template")
            override fun execute(input: String): String {
                executions += 1
                return "saved:$input"
            }
        })
        fixture.engine.start()

        val request = ManaTaskPlanningRequest(
            id = "runtime-goal",
            objective = "Record a local observation",
            principal = "owner"
        )
        val report = runSuspend {
            fixture.engine.executeGoal(
                request,
                ManaTaskPlanner { task, available ->
                    assertEquals(listOf("microworld.observe"), available)
                    ManaExecutionPlan(
                        task.id,
                        task.objective,
                        listOf(ManaPlannedAction("step.observe", "microworld.observe", "owner", "signal"))
                    )
                }
            )
        }

        assertTrue(report.completed)
        assertEquals(1, executions)
        assertEquals("saved:signal", report.actionResults.single().result?.output)
    }

    @Test fun stopsSystemAndPersistsMicroworldPause() {
        val fixture = fixture(FakeReasoner())
        fixture.engine.start()
        val stopped = fixture.engine.stop()
        assertEquals(ManaEngineState.STOPPED, stopped.state)
        assertEquals(BootPhase.STOPPED, stopped.systemPhase)
        assertEquals(MicroworldRunState.PAUSED, fixture.worldStore.load().runState)
    }

    @Test fun failedSystemBootLeavesEngineDegraded() {
        val system = ManaSystemCore(DeviceFacts("RMX5566RU", "bengal", 36, "5.15.197", "arm64-v8a"))
        system.register(object : ManaSystemModule {
            override val id = "engine.fail"
            override fun start(context: ManaSystemContext) { error("synthetic boot failure") }
        })
        val memory = ManaMemoryService(MemoryStore())
        val worldStore = WorldStore()
        val world = ManaMicroworldService(worldStore)
        val engine = ManaEngineRuntime(system, FakeReasoner(), memory, world, ManaShogun(ManaHydraRegistry(ManaSecurityService())))
        val health = engine.start()
        assertEquals(ManaEngineState.DEGRADED, health.state)
        assertNotNull(health.lastFailure)
    }
}
