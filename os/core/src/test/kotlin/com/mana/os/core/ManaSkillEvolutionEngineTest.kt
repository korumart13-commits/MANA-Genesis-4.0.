package com.mana.os.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaSkillEvolutionEngineTest {
    private class SkillStore(initial: List<ManaSkill> = emptyList()) : ManaSkillStore {
        private var values = initial
        override fun readAll() = values.toList()
        override fun writeAll(skills: List<ManaSkill>) { values = skills.toList() }
    }

    private fun setup(maxFailures: Int = 3): Triple<ManaSkillEvolutionEngine, ManaSecurityService, MutableList<String>> {
        val security = ManaSecurityService()
        val calls = mutableListOf<String>()
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "device.open_settings"
            override val capability = SecurityCapability("owner", "device.settings", SecurityAction.EXECUTE)
            override fun execute(input: String): String {
                calls += input
                return "opened:$input"
            }
        })
        return Triple(ManaSkillEvolutionEngine(SkillStore(), ManaShogun(hydra), hydra, maxFailures), security, calls)
    }

    private fun report(id: String, vararg tools: String) = ShogunTaskReport(
        taskId = id,
        results = tools.map { ManaHydraResult(it, "ok", Instant.parse("2026-12-05T00:00:00Z")) },
        completed = true
    )

    private fun draft() = ManaSkillDraft(
        id = "open_wifi_settings",
        title = "Open Wi-Fi settings",
        description = "Open the Android Wi-Fi settings panel",
        triggerPhrases = listOf("open wifi settings", "show wi-fi settings"),
        steps = listOf(ManaSkillStep("device.open_settings", "wifi"))
    )

    @Test fun encryptedDiarySkillStoreRestoresSkillMetadataAndCounters() {
        val diary = object : ManaDiaryStore {
            private var entries = emptyList<ManaDiaryEntry>()
            override fun readAll(): List<ManaDiaryEntry> = entries.toList()
            override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
        }
        val store = EncryptedFileManaSkillStore(diary)
        val created = Instant.parse("2026-12-05T00:00:00Z")
        val skill = ManaSkill(
            id = "open_wifi_settings",
            title = "Open Wi-Fi settings",
            description = "Open the Android Wi-Fi settings panel",
            triggerPhrases = listOf("open wifi settings"),
            steps = listOf(ManaSkillStep("device.open_settings", "wifi")),
            version = 2,
            successCount = 4,
            failureCount = 1,
            consecutiveFailures = 0,
            enabled = true,
            createdAt = created,
            lastValidatedAt = created.plusSeconds(60),
            lastExecutedAt = created.plusSeconds(120)
        )
        store.writeAll(listOf(skill))
        assertEquals(skill, store.readAll().single())
    }
    @Test fun skillRequiresTwoSuccessfulMatchingExecutionTraces() {
        val (engine, _, _) = setup()
        val failed = ShogunTaskReport("discovery", emptyList(), false, "tool failed")
        assertFailsWith<IllegalArgumentException> {
            engine.learn(draft(), ManaSkillEvidence(failed, report("validation", "device.open_settings")))
        }
        assertFailsWith<IllegalArgumentException> {
            engine.learn(draft(), ManaSkillEvidence(report("same", "device.open_settings"), report("same", "device.open_settings")))
        }
        assertFailsWith<IllegalArgumentException> {
            engine.learn(draft(), ManaSkillEvidence(report("discovery", "device.open_settings"), report("validation", "another.tool")))
        }
    }

    @Test fun verifiedSkillCanBeReusedAndPermissionIsCheckedAgain() {
        val (engine, security, calls) = setup()
        val capability = SecurityCapability("owner", "device.settings", SecurityAction.EXECUTE)
        val skill = engine.learn(
            draft(),
            ManaSkillEvidence(report("discovery", "device.open_settings"), report("validation", "device.open_settings")),
            Instant.parse("2026-12-05T00:00:00Z")
        )
        assertEquals(1, skill.version)
        assertTrue(engine.find("open wi-fi settings").any { it.id == skill.id })

        security.grant(SecurityGrant(capability))
        val success = engine.execute(skill.id, "owner")
        assertTrue(success.completed)
        assertEquals(listOf("wifi"), calls)
        assertEquals(1, engine.all().single().successCount)

        security.revoke(capability)
        val denied = engine.execute(skill.id, "owner")
        assertFalse(denied.completed)
        assertEquals(1, calls.size, "Hydra must re-check permissions when a stored skill is replayed")
        assertEquals(1, engine.all().single().failureCount)
    }

    @Test fun skillRequiresVariablesAndNeverStoresCredentialMaterial() {
        val (engine, _, _) = setup()
        val variableDraft = draft().copy(
            steps = listOf(ManaSkillStep("device.open_settings", "{{screen}}"))
        )
        val learned = engine.learn(
            variableDraft,
            ManaSkillEvidence(report("discovery", "device.open_settings"), report("validation", "device.open_settings"))
        )
        assertFailsWith<IllegalStateException> { engine.execute(learned.id, "owner") }

        assertFailsWith<IllegalArgumentException> {
            ManaSkillStep("device.open_settings", "api_key=sk-12345678901234567890")
        }
    }

    @Test fun generalizesRepeatedInputsWithoutChangingTheStableActionContext() {
        val first = listOf(ManaSkillStep("device.open_settings", "settings: wifi panel"))
        val second = listOf(ManaSkillStep("device.open_settings", "settings: bluetooth panel"))

        val generalized = ManaSkillTemplateGeneralizer.generalize(first, second)

        assertEquals("settings: {{input_1}} panel", generalized?.single()?.inputTemplate)
    }

    @Test fun generalizesSimpleDynamicValuesAndRejectsUnrelatedFreeFormInputs() {
        val first = listOf(ManaSkillStep("device.open_settings", "wifi"))
        val second = listOf(ManaSkillStep("device.open_settings", "bluetooth"))
        assertEquals("{{input_1}}", ManaSkillTemplateGeneralizer.generalize(first, second)?.single()?.inputTemplate)

        val unrelatedA = listOf(ManaSkillStep("device.open_settings", "open settings"))
        val unrelatedB = listOf(ManaSkillStep("device.open_settings", "launch camera"))
        assertEquals(null, ManaSkillTemplateGeneralizer.generalize(unrelatedA, unrelatedB))
    }

    @Test fun generalizedSkillExecutesWithTheCurrentRequestValue() {
        val (engine, security, calls) = setup()
        val capability = SecurityCapability("owner", "device.settings", SecurityAction.EXECUTE)
        security.grant(SecurityGrant(capability))
        val generalized = ManaSkillTemplateGeneralizer.generalize(
            listOf(ManaSkillStep("device.open_settings", "settings: wifi panel")),
            listOf(ManaSkillStep("device.open_settings", "settings: bluetooth panel"))
        )!!.single()
        val learned = engine.learn(
            draft().copy(steps = listOf(generalized)),
            ManaSkillEvidence(report("discovery", "device.open_settings"), report("validation", "device.open_settings"))
        )

        val result = engine.execute(learned.id, "owner", mapOf("input_1" to "mobile data"))

        assertTrue(result.completed)
        assertEquals(listOf("settings: mobile data panel"), calls)
    }

    @Test fun pendingLearningEvidenceSurvivesEngineRecreation() {
        val diary = object : ManaDiaryStore {
            private var entries = emptyList<ManaDiaryEntry>()
            override fun readAll(): List<ManaDiaryEntry> = entries.toList()
            override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
        }
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaHydraTool {
            override val id = "device.open_settings"
            override val capability = SecurityCapability("owner", "device.settings", SecurityAction.EXECUTE)
            override fun execute(input: String) = "opened:$input"
        })
        val shogun = ManaShogun(hydra)
        val firstEngine = ManaSkillEvolutionEngine(EncryptedFileManaSkillStore(diary), shogun, hydra)
        val firstPlan = ManaTaskPlan(
            "Open the requested settings panel",
            listOf(ManaTaskPlanStep("device.open_settings", "settings: wifi panel", DataSensitivity.PUBLIC))
        )
        assertEquals(null, firstEngine.observeSuccessfulPlan(firstPlan, report("first-run", "device.open_settings")))

        val restoredEngine = ManaSkillEvolutionEngine(EncryptedFileManaSkillStore(diary), shogun, hydra)
        val secondPlan = firstPlan.copy(
            steps = listOf(ManaTaskPlanStep("device.open_settings", "settings: bluetooth panel", DataSensitivity.PUBLIC))
        )
        val learned = restoredEngine.observeSuccessfulPlan(
            secondPlan,
            report("second-run", "device.open_settings")
        )

        assertEquals("settings: {{input_1}} panel", learned?.steps?.single()?.inputTemplate)
        assertEquals(1, EncryptedFileManaSkillStore(diary).readObservations().size)
    }

    @Test fun threeConsecutiveFailuresDisableAStoredSkill() {
        val (engine, _, _) = setup()
        val skill = engine.learn(
            draft(),
            ManaSkillEvidence(report("discovery", "device.open_settings"), report("validation", "device.open_settings"))
        )
        repeat(3) { engine.execute(skill.id, "owner") }
        val disabled = engine.all().single()
        assertFalse(disabled.enabled)
        assertEquals(3, disabled.consecutiveFailures)
        assertFailsWith<IllegalStateException> { engine.execute(skill.id, "owner") }
    }
}
