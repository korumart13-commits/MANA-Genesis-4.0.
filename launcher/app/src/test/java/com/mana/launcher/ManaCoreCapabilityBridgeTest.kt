package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraCall
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaMemoryItem
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaMemoryStore
import com.mana.os.core.ManaSecurityService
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
    }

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
        val bridge = ManaCoreCapabilityBridge(memory(), FakeHost(), security, hydra)
        bridge.register()

        assertTrue(hydra.registeredTools().containsAll(
            listOf(
                "memory.search_public",
                "memory.public_stats",
                "skills.find",
                "skills.execute",
                "engine.status"
            )
        ))
    }

    @Test fun publicMemorySearchNeverReturnsPersonalOrSecretItems() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), FakeHost(), security, hydra).register()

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
        ManaCoreCapabilityBridge(memory(), FakeHost(), security, hydra).register()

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
        ManaCoreCapabilityBridge(memory(), host, security, hydra).register()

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
        ManaCoreCapabilityBridge(memory(), host, security, hydra).register()

        val result = runCatching {
            hydra.invoke(ManaHydraCall("skills.execute", "owner", "{\"skillId\":\"bad id\"}"))
        }
        assertTrue(result.isFailure)
        assertTrue(host.executedSkillId == null)
    }

    @Test fun unknownPrincipalCannotReuseOwnerGrant() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        ManaCoreCapabilityBridge(memory(), FakeHost(), security, hydra).register()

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

        ManaCoreCapabilityBridge(memory(), FakeHost(), security, hydra).register()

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
