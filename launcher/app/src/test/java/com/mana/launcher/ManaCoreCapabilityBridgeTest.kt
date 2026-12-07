package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraCall
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaMemoryItem
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaMemoryStore
import com.mana.os.core.ManaDiaryEntry
import com.mana.os.core.ManaDiaryStore
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaLifeTaskStore
import com.mana.os.core.ManaSmartReceptionistPolicy
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ManaCoreCapabilityBridgeTest {
    private class MemoryStore(initial: List<ManaMemoryItem>) : ManaMemoryStore {
        private var items = initial.toList()
        override fun readAll(): List<ManaMemoryItem> = items.toList()
        override fun writeAll(items: List<ManaMemoryItem>) { this.items = items.toList() }
    }

    private class FakeHost : ManaCoreCapabilityHost {
        var executedSkillId: String? = null
        var executedVariables: Map<String, String> = emptyMap()
        var addedGoalDescription: String? = null
        var addedGoalSelfProposed: Boolean? = null
        var completedGoalId: String? = null

        override fun engineStatus() = JSONObject()
            .put("state", "READY")
            .put("verifiedSkillCount", 2)

        override fun findSkills(query: String, limit: Int) = JSONArray()
            .put(
                JSONObject()
                    .put("id", "open_app_then_link")
                    .put("title", "Open an app and a link")
                    .put("description", "A previously verified workflow")
            )

        override fun executeSkill(skillId: String, variables: Map<String, String>): JSONObject {
            executedSkillId = skillId
            executedVariables = variables
            return JSONObject()
                .put("taskId", "skill-test-1")
                .put("completed", true)
                .put("results", JSONArray())
        }

        override fun personalitySnapshot() = JSONObject()
            .put("modelType", "stored_behavioral_self_model")
            .put("preferences", JSONArray().put(JSONObject().put("value", "direct communication")))
            .put("goals", JSONArray())
            .put("note", "behavioral model")

        override fun personalityReflections(limit: Int) = JSONArray()
            .put(JSONObject().put("text", "Improve recovery diagnostics"))

        override fun addPersonalityGoal(description: String, selfProposed: Boolean): JSONObject {
            addedGoalDescription = description
            addedGoalSelfProposed = selfProposed
            return JSONObject().put("id", "goal-1").put("description", description)
        }

        override fun completePersonalityGoal(id: String): JSONObject {
            completedGoalId = id
            return JSONObject().put("id", id).put("completedAt", "2026-12-08T00:00:00Z")
        }
    }


    private class DiaryStore(initial: List<ManaDiaryEntry> = emptyList()) : ManaDiaryStore {
        private var entries = initial.toList()
        override fun readAll(): List<ManaDiaryEntry> = entries.toList()
        override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
    }

    private fun diary(): ManaDiaryService = ManaDiaryService(DiaryStore())

    private class LifeTaskStore(initial: List<ManaLifeTask> = emptyList()) : ManaLifeTaskStore {
        private var tasks = initial.toList()
        override fun readAll(): List<ManaLifeTask> = tasks.toList()
        override fun writeAll(tasks: List<ManaLifeTask>) { this.tasks = tasks.toList() }
    }

    private fun lifeManager(): ManaLifeManagerService = ManaLifeManagerService(LifeTaskStore())

    private fun memory(): ManaMemoryService = ManaMemoryService(
        MemoryStore(
            listOf(
                ManaMemoryItem(
                    id = "public-1",
                    category = "Project",
                    content = "MANA public release notes",
                    sensitivity = DataSensitivity.PUBLIC,
                    createdAt = Instant.parse("2026-01-01T00:00:00Z")
                ),
                ManaMemoryItem(
                    id = "personal-1",
                    category = "Private",
                    content = "A private owner note",
                    sensitivity = DataSensitivity.PERSONAL,
                    createdAt = Instant.parse("2026-01-02T00:00:00Z")
                ),
                ManaMemoryItem(
                    id = "secret-1",
                    category = "Credentials",
                    content = "must never leave the secret store",
                    sensitivity = DataSensitivity.SECRET,
                    createdAt = Instant.parse("2026-01-03T00:00:00Z")
                )
            )
        )
    )

    @Test fun registersEngineMemoryAndSkillToolsThroughHydra() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val bridge = ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra)
        bridge.register()

        assertTrue(hydra.registeredTools().containsAll(
            listOf(
                "memory.search_public",
                "memory.public_stats",
                "skills.find",
                "skills.execute",
                "engine.status",
                "personality.snapshot",
                "personality.reflections.read",
                "personality.goal.add",
                "personality.goal.complete",
                "memory.search_personal",
                "memory.search_sensitive",
                "memory.remember_personal",
                "memory.remember_sensitive",
                "diary.search",
                "diary.entry.create",
                "diary.entry.update"
            )
        ))
    }

    @Test fun publicMemorySearchNeverReturnsPersonalOrSecretItems() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val result = hydra.invoke(
            ManaHydraCall(
                toolId = "memory.search_public",
                principal = "owner",
                input = JSONObject().put("query", "MANA").put("limit", 10).toString(),
                sensitivity = DataSensitivity.PERSONAL
            )
        )
        val items = JSONObject(result.output).getJSONArray("items")
        assertEquals(1, items.length())
        assertEquals("public-1", items.getJSONObject(0).getString("id"))
        assertFalse(result.output.contains("A private owner note"))
        assertFalse(result.output.contains("must never leave"))
    }

    @Test fun publicStatsDoesNotIncludePrivateOrSecretCounts() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val result = hydra.invoke(
            ManaHydraCall("memory.public_stats", "owner", "{}")
        )
        val stats = JSONObject(result.output)
        assertEquals(1, stats.getInt("publicMemoryItems"))
        assertEquals("PUBLIC only", stats.getString("classification"))
    }

    @Test fun skillSearchReturnsSummariesAndExecutionUsesTheEngineHost() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val host = FakeHost()
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), host, security, hydra).register()

        val search = hydra.invoke(
            ManaHydraCall("skills.find", "owner", JSONObject().put("query", "open app").toString())
        )
        val foundSkills = JSONArray(search.output)
        assertEquals(1, foundSkills.length())
        assertEquals("open_app_then_link", foundSkills.getJSONObject(0).getString("id"))

        val execute = hydra.invoke(
            ManaHydraCall(
                "skills.execute",
                "owner",
                JSONObject()
                    .put("skillId", "open_app_then_link")
                    .put("variables", JSONObject().put("package_name", "com.example.app"))
                    .toString()
            )
        )
        assertTrue(JSONObject(execute.output).getBoolean("completed"))
        assertEquals("open_app_then_link", host.executedSkillId)
        assertEquals("com.example.app", host.executedVariables["package_name"])
    }

    @Test fun invalidSkillInputIsRejectedBeforeHostInvocation() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val host = FakeHost()
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), host, security, hydra).register()

        val result = runCatching {
            hydra.invoke(ManaHydraCall("skills.execute", "owner", "{\"skillId\":\"bad id\"}"))
        }
        assertTrue(result.isFailure)
        assertTrue(host.executedSkillId == null)
    }


    @Test fun personalityStateIsRegisteredButRequiresAnExplicitOwnerGrant() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val stateCapability = SecurityCapability("owner", "personality.state.read", SecurityAction.READ)
        assertTrue(hydra.registeredCapabilities().contains(stateCapability))
        val denied = runCatching {
            hydra.invoke(ManaHydraCall("personality.snapshot", "owner", "{}"))
        }
        assertTrue(denied.isFailure)
        assertTrue(denied.exceptionOrNull()?.message?.contains("No explicit grant") == true)

        security.grant(SecurityGrant(stateCapability))
        val snapshot = JSONObject(
            hydra.invoke(ManaHydraCall("personality.snapshot", "owner", "{}")).output
        )
        assertEquals("stored_behavioral_self_model", snapshot.getString("modelType"))
        assertTrue(snapshot.getJSONArray("preferences").length() > 0)
    }

    @Test fun reflectionsAndGoalChangesUseSeparatePersistentGrantScopes() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val host = FakeHost()
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), host, security, hydra).register()

        val reflectionCapability = SecurityCapability(
            "owner", "personality.reflections.read", SecurityAction.READ
        )
        val goalCapability = SecurityCapability(
            "owner", "personality.goals.write", SecurityAction.WRITE
        )
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("personality.reflections.read", "owner", "{}"))
        }.isFailure)
        assertTrue(runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "personality.goal.add",
                    "owner",
                    JSONObject().put("description", "Improve engine recovery").toString()
                )
            )
        }.isFailure)

        security.grant(SecurityGrant(reflectionCapability))
        val reflections = JSONObject(
            hydra.invoke(
                ManaHydraCall("personality.reflections.read", "owner", JSONObject().put("limit", 2).toString())
            ).output
        ).getJSONArray("items")
        assertEquals("Improve recovery diagnostics", reflections.getJSONObject(0).getString("text"))

        security.grant(SecurityGrant(goalCapability))
        val added = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    "personality.goal.add",
                    "owner",
                    JSONObject().put("description", "Improve engine recovery").put("selfProposed", false).toString()
                )
            ).output
        )
        assertEquals("goal-1", added.getString("id"))
        assertEquals("Improve engine recovery", host.addedGoalDescription)
        assertEquals(false, host.addedGoalSelfProposed)

        hydra.invoke(
            ManaHydraCall(
                "personality.goal.complete",
                "owner",
                JSONObject().put("id", "goal-1").toString()
            )
        )
        assertEquals("goal-1", host.completedGoalId)
    }


    @Test fun personalAndSensitiveMemoryRequireSeparateGrantsAndNeverCrossLeak() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val memory = memory().also {
            it.remember("Sensitive", "private medical context", DataSensitivity.SENSITIVE)
        }
        ManaCoreCapabilityBridge(memory, diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("memory.search_personal", "owner", "{}"))
        }.isFailure)
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("memory.search_sensitive", "owner", "{}"))
        }.isFailure)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "memory.personal.read", SecurityAction.READ
        )))
        val personal = JSONObject(
            hydra.invoke(ManaHydraCall("memory.search_personal", "owner", "{}")).output
        ).getJSONArray("items")
        assertEquals(1, personal.length())
        assertEquals("personal-1", personal.getJSONObject(0).getString("id"))
        assertFalse(personal.toString().contains("private medical context"))

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "memory.sensitive.read", SecurityAction.READ
        )))
        val sensitive = JSONObject(
            hydra.invoke(ManaHydraCall("memory.search_sensitive", "owner", "{}")).output
        ).getJSONArray("items")
        assertEquals(1, sensitive.length())
        assertEquals("SENSITIVE", sensitive.getJSONObject(0).getString("sensitivity"))
        assertFalse(sensitive.toString().contains("A private owner note"))
        assertFalse(sensitive.toString().contains("must never leave"))
    }

    @Test fun memoryWritesAreSplitBySensitivityAndNeedSeparateOwnerGrants() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val memory = memory()
        ManaCoreCapabilityBridge(memory, diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val personalInput = JSONObject()
            .put("category", "Project")
            .put("content", "Hermes bot preference")
            .toString()
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("memory.remember_personal", "owner", personalInput))
        }.isFailure)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "memory.personal.write", SecurityAction.WRITE
        )))
        val personal = JSONObject(
            hydra.invoke(ManaHydraCall("memory.remember_personal", "owner", personalInput)).output
        )
        assertEquals("PERSONAL", personal.getString("sensitivity"))

        val sensitiveInput = JSONObject()
            .put("category", "Private")
            .put("content", "sensitive local note")
            .toString()
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("memory.remember_sensitive", "owner", sensitiveInput))
        }.isFailure)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "memory.sensitive.write", SecurityAction.WRITE
        )))
        val sensitive = JSONObject(
            hydra.invoke(ManaHydraCall("memory.remember_sensitive", "owner", sensitiveInput)).output
        )
        assertEquals("SENSITIVE", sensitive.getString("sensitivity"))
        assertEquals(1, memory.recall().count { it.sensitivity == DataSensitivity.PERSONAL && it.content == "Hermes bot preference" })
        assertEquals(1, memory.recall().count { it.sensitivity == DataSensitivity.SENSITIVE && it.content == "sensitive local note" })
    }

    @Test fun diaryReadAndWriteAreSeparateConsentGatedCapabilities() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val diary = diary()
        ManaCoreCapabilityBridge(memory(), diary, lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val readCapability = SecurityCapability(
            "owner", "diary.entries.read", SecurityAction.READ
        )
        val writeCapability = SecurityCapability(
            "owner", "diary.entries.write", SecurityAction.WRITE
        )
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("diary.search", "owner", "{}"))
        }.isFailure)
        val createInput = JSONObject()
            .put("title", "Hermes integration")
            .put("body", "Connect Diary through explicit owner grants.")
            .put("tags", JSONArray().put("MANA").put("Hermes"))
            .toString()
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("diary.entry.create", "owner", createInput))
        }.isFailure)

        security.grant(SecurityGrant(writeCapability))
        val created = JSONObject(
            hydra.invoke(ManaHydraCall("diary.entry.create", "owner", createInput)).output
        )
        assertEquals("Hermes integration", created.getString("title"))
        val id = created.getString("id")

        val updatedInput = JSONObject()
            .put("id", id)
            .put("title", "Hermes integration — updated")
            .put("body", "Diary writes stay local and encrypted.")
            .put("tags", JSONArray().put("MANA").put("verified"))
            .toString()
        val updated = JSONObject(
            hydra.invoke(ManaHydraCall("diary.entry.update", "owner", updatedInput)).output
        )
        assertEquals("Hermes integration — updated", updated.getString("title"))

        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("diary.search", "owner", "{}"))
        }.isFailure)
        security.grant(SecurityGrant(readCapability))
        val searched = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    "diary.search",
                    "owner",
                    JSONObject().put("query", "encrypted").toString()
                )
            ).output
        ).getJSONArray("items")
        assertEquals(1, searched.length())
        assertEquals(id, searched.getJSONObject(0).getString("id"))
        assertEquals("Diary writes stay local and encrypted.", searched.getJSONObject(0).getString("body"))
    }

    @Test fun diaryRejectsUnknownFieldsAndMalformedTagsBeforeWriting() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val diary = diary()
        ManaCoreCapabilityBridge(memory(), diary, lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "diary.entries.write", SecurityAction.WRITE
        )))

        val unknownField = runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "diary.entry.create",
                    "owner",
                    JSONObject().put("title", "Title").put("body", "Body").put("sendToCloud", true).toString()
                )
            )
        }
        assertTrue(unknownField.isFailure)

        val invalidTags = runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "diary.entry.create",
                    "owner",
                    JSONObject().put("title", "Title").put("body", "Body")
                        .put("tags", JSONArray().put(42)).toString()
                )
            )
        }
        assertTrue(invalidTags.isFailure)
        assertTrue(diary.search("").isEmpty())
    }


    @Test fun lifeManagerToolsRequireSeparateReadAndWriteOwnerGrants() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val life = lifeManager()
        ManaCoreCapabilityBridge(memory(), diary(), life, ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        assertTrue(hydra.registeredTools().containsAll(
            listOf("life.tasks.list", "life.task.add", "life.task.complete")
        ))
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("life.tasks.list", "owner", "{}"))
        }.isFailure)

        val addInput = JSONObject()
            .put("title", "Prepare Hermes bot test")
            .put("dueAt", "2027-01-15T10:00:00Z")
            .toString()
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("life.task.add", "owner", addInput))
        }.isFailure)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "life.tasks.write", SecurityAction.WRITE
        )))
        val created = JSONObject(
            hydra.invoke(ManaHydraCall("life.task.add", "owner", addInput)).output
        )
        assertEquals("Prepare Hermes bot test", created.getString("title"))
        assertFalse(created.getBoolean("completed"))
        assertFalse(created.getBoolean("requiresConfirmation"))
        val taskId = created.getString("id")

        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("life.tasks.list", "owner", "{}"))
        }.isFailure)
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "life.tasks.read", SecurityAction.READ
        )))
        val listed = JSONObject(
            hydra.invoke(ManaHydraCall("life.tasks.list", "owner", "{}")).output
        ).getJSONArray("items")
        assertEquals(1, listed.length())
        assertEquals(taskId, listed.getJSONObject(0).getString("id"))

        val completed = JSONObject(
            hydra.invoke(
                ManaHydraCall("life.task.complete", "owner", JSONObject().put("id", taskId).toString())
            ).output
        )
        assertTrue(completed.getBoolean("completed"))
    }

    @Test fun lifeManagerCannotSelfApproveConfirmationRequiredTasks() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val life = lifeManager()
        ManaCoreCapabilityBridge(memory(), diary(), life, ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "life.tasks.write", SecurityAction.WRITE
        )))

        val task = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    "life.task.add",
                    "owner",
                    JSONObject()
                        .put("title", "Send an important message")
                        .put("requiresConfirmation", true)
                        .toString()
                )
            ).output
        )
        assertTrue(task.getBoolean("requiresConfirmation"))
        val result = runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "life.task.complete",
                    "owner",
                    JSONObject().put("id", task.getString("id")).toString()
                )
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Owner confirmation is required") == true)
        assertFalse(life.list(includeCompleted = true).single().completed)
    }

    @Test fun lifeManagerRejectsUnknownFieldsAndInvalidDueDates() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val life = lifeManager()
        ManaCoreCapabilityBridge(memory(), diary(), life, ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "life.tasks.write", SecurityAction.WRITE
        )))

        assertTrue(runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "life.task.add",
                    "owner",
                    JSONObject().put("title", "Task").put("runNow", true).toString()
                )
            )
        }.isFailure)
        assertTrue(runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "life.task.add",
                    "owner",
                    JSONObject().put("title", "Task").put("dueAt", "tomorrow").toString()
                )
            )
        }.isFailure)
        assertTrue(life.list(includeCompleted = true).isEmpty())
    }


    @Test fun receptionistPolicyIsVisibleOnlyAfterSeparateOwnerGrant() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(
            memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra
        ).register()

        assertTrue(hydra.registeredTools().containsAll(
            listOf("receptionist.policy", "receptionist.assess_incoming_call")
        ))
        assertTrue(runCatching {
            hydra.invoke(ManaHydraCall("receptionist.policy", "owner", "{}"))
        }.isFailure)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "receptionist.policy.read", SecurityAction.READ
        )))
        val policy = JSONObject(
            hydra.invoke(ManaHydraCall("receptionist.policy", "owner", "{}")).output
        )
        assertEquals("playful", policy.getString("personality"))
        assertEquals(10, policy.getInt("delaySeconds"))
        assertTrue(policy.getBoolean("summarizeCalls"))
        assertTrue(policy.getBoolean("handleUnknownNumbers"))
        assertFalse(policy.getBoolean("callScreeningActive"))
        assertFalse(policy.getBoolean("autoAnswerEnabled"))
        assertFalse(policy.getBoolean("recordingEnabled"))
        assertTrue(policy.getBoolean("requiresOwnerConsent"))
    }

    @Test fun receptionistAssessmentRequiresBothItsGrantAndLocalContactLookupGrants() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        var queriedPhone: String? = null
        ManaContactCapabilityBridge(
            object : ManaContactLookupPort {
                override fun hasPermission() = true
                override fun findByPhone(phone: String): ManaContactMatch? {
                    queriedPhone = phone
                    return null
                }
            },
            hydra
        ).register()
        ManaCoreCapabilityBridge(
            memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra
        ).register()

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "receptionist.assessment.read", SecurityAction.READ
        )))
        val input = JSONObject().put("phone", "+358 40 123 4567").toString()
        assertTrue(runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "receptionist.assess_incoming_call",
                    "owner",
                    input,
                    DataSensitivity.SENSITIVE
                )
            )
        }.isFailure)
        assertEquals(null, queriedPhone)

        security.grant(SecurityGrant(SecurityCapability(
            "owner", "contacts.lookup", SecurityAction.READ
        )))
        val result = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    "receptionist.assess_incoming_call",
                    "owner",
                    input,
                    DataSensitivity.SENSITIVE
                )
            ).output
        )
        assertEquals("+358 40 123 4567", queriedPhone)
        assertFalse(result.getBoolean("callerKnown"))
        assertTrue(result.getBoolean("unknownCaller"))
        assertEquals(10, result.getInt("delaySeconds"))
        assertTrue(result.getBoolean("offerSummary"))
        assertTrue(result.getBoolean("requiresOwnerConsent"))
        assertFalse(result.getBoolean("callScreeningActive"))
        assertFalse(result.getBoolean("automationPerformed"))
        assertFalse(result.getBoolean("recordingStarted"))
        assertFalse(result.toString().contains("+358 40 123 4567"))
    }

    @Test fun receptionistRecognizedCallerIsNotMarkedUnknownAndNoCallActionOccurs() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaContactCapabilityBridge(
            object : ManaContactLookupPort {
                override fun hasPermission() = true
                override fun findByPhone(phone: String) = ManaContactMatch(7L, "Known contact", phone)
            },
            hydra
        ).register()
        ManaCoreCapabilityBridge(
            memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra
        ).register()
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "receptionist.assessment.read", SecurityAction.READ
        )))
        security.grant(SecurityGrant(SecurityCapability(
            "owner", "contacts.lookup", SecurityAction.READ
        )))

        val result = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    "receptionist.assess_incoming_call",
                    "owner",
                    JSONObject().put("phone", "+358401234567").toString(),
                    DataSensitivity.SENSITIVE
                )
            ).output
        )
        assertTrue(result.getBoolean("callerKnown"))
        assertFalse(result.getBoolean("unknownCaller"))
        assertFalse(result.toString().contains("Known contact"))
        assertTrue(result.getBoolean("requiresOwnerConsent"))
        assertFalse(result.getBoolean("automationPerformed"))
    }

    @Test fun unknownPrincipalCannotReuseOwnerGrant() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val result = runCatching {
            hydra.invoke(
                ManaHydraCall(
                    "memory.search_public",
                    principal = "untrusted-client",
                    input = JSONObject().put("query", "MANA").toString()
                )
            )
        }
        assertTrue(result.isFailure)
    }
    @Test fun toolRegistrationDoesNotUndoPriorOwnerDenial() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        val capability = com.mana.os.core.SecurityCapability(
            "owner",
            "memory.public.read",
            com.mana.os.core.SecurityAction.READ
        )
        security.deny(capability)

        ManaCoreCapabilityBridge(memory(), diary(), lifeManager(), ManaSmartReceptionistPolicy(), FakeHost(), security, hydra).register()

        val result = runCatching {
            hydra.invoke(
                ManaHydraCall(
                    toolId = "memory.search_public",
                    principal = "owner",
                    input = JSONObject().put("query", "MANA").toString()
                )
            )
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Explicitly denied") == true)
    }

}
