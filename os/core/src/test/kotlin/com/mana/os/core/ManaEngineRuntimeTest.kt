package com.mana.os.core

import kotlinx.coroutines.runBlocking

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        val worldStore: WorldStore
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
        personality: ManaPersonalityService? = null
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
        val shogun = ManaShogun(ManaHydraRegistry(security))
        val engine = ManaEngineRuntime(
            system, reasoner, memory, world, shogun,
            Clock.fixed(Instant.parse("2026-11-26T20:00:00Z"), ZoneOffset.UTC),
            personality = personality
        )
        return Fixture(engine, memory, worldStore)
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


    private fun privatePersonality(): ManaPersonalityService =
        ManaPersonalityService(InMemoryManaPersonalityStore()).also { personality ->
            personality.observePreference(
                "prefers deep blue", "owner-confirmed-preference", explicitlyConfirmedByOwner = true
            )
            personality.addGoal("finish private recovery roadmap", selfProposed = false)
            personality.addReflection("private reflection should stay on device")
        }

    @Test fun personalityContextDoesNotReachCloudWithoutSeparateConsent() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner, privatePersonality())
        fixture.engine.start()

        runSuspend {
            fixture.engine.think(ManaEngineRequest("ordinary question", allowCloud = true))
        }

        val prompt = reasoner.lastRequest!!.prompt
        assertTrue(reasoner.lastRequest!!.allowCloud)
        assertFalse(prompt.contains("prefers deep blue"))
        assertFalse(prompt.contains("finish private recovery roadmap"))
        assertFalse(prompt.contains("private reflection should stay on device"))
    }

    @Test fun personalityContextMayReachCloudOnlyWithSeparateExplicitConsent() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner, privatePersonality())
        fixture.engine.start()

        runSuspend {
            fixture.engine.think(
                ManaEngineRequest(
                    "ordinary question",
                    allowCloud = true,
                    allowPersonalMemoryToCloud = true
                )
            )
        }

        val prompt = reasoner.lastRequest!!.prompt
        assertTrue(reasoner.lastRequest!!.allowCloud)
        assertTrue(prompt.contains("prefers deep blue"))
        assertTrue(prompt.contains("finish private recovery roadmap"))
        assertTrue(prompt.contains("private reflection should stay on device"))
    }

    @Test fun sensitiveRequestsKeepPersonalityContextLocal() {
        val reasoner = FakeReasoner()
        val fixture = fixture(reasoner, privatePersonality())
        fixture.engine.start()

        runSuspend {
            fixture.engine.think(
                ManaEngineRequest("sensitive question", allowCloud = true, sensitive = true)
            )
        }

        val prompt = reasoner.lastRequest!!.prompt
        assertFalse(reasoner.lastRequest!!.allowCloud)
        assertTrue(prompt.contains("prefers deep blue"))
        assertTrue(prompt.contains("private reflection should stay on device"))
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
    @Test fun complexRequestsUseCollectiveNeuralMeshBeforeSynthesis() = runBlocking {
        val fixture = fixture(FakeReasoner())
        fixture.engine.start()
        val response = fixture.engine.think(
            ManaEngineRequest(
                text = "Разработай архитектуру приложения, сравни несколько вариантов, проанализируй риски и предложи пошаговый план реализации с проверками безопасности и производительности."
            )
        )
        assertNotNull(response.neuralMeshReport)
        assertEquals(3, response.neuralMeshReport!!.successfulClones)
        assertEquals(0, response.neuralMeshReport!!.failedClones)
    }


    @Test fun streamedReasoningKeepsInternalActionPlanOutOfVisibleChunks() {
        val internalPlan = "До плана.\\n<MANA_PLAN_V1>повреждённый блок"
        val reasoner = object : ManaReasoningPort {
            override suspend fun respond(request: ManaReasoningRequest) =
                ManaReasoningResult(internalPlan, "local-test", true)

            override suspend fun respondStreaming(
                request: ManaReasoningRequest,
                onChunk: (String) -> Unit
            ): ManaReasoningResult {
                internalPlan.chunked(5).forEach(onChunk)
                return ManaReasoningResult(internalPlan, "local-test", true)
            }
        }
        val fixture = fixture(reasoner)
        fixture.engine.start()
        val chunks = mutableListOf<String>()
        val response = runSuspend {
            fixture.engine.think(ManaEngineRequest("Выполни задачу"), chunks::add)
        }
        val streamedText = chunks.joinToString("")
        assertEquals(response.text, streamedText)
        assertTrue(streamedText.startsWith("До плана."))
        assertTrue(streamedText.contains("План действий MANA не прошёл проверку формата"))
        assertFalse(streamedText.contains(ManaTaskPlanParser.START))
        assertFalse(streamedText.contains("повреждённый блок"))
    }

    @Test fun simpleRequestsKeepSinglePassReasoning() = runBlocking {
        val fixture = fixture(FakeReasoner())
        fixture.engine.start()
        val response = fixture.engine.think(ManaEngineRequest("Привет!"))
        assertEquals(null, response.neuralMeshReport)
    }

}
