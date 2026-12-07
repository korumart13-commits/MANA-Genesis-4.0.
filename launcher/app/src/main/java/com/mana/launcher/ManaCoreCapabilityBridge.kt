package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import org.json.JSONArray
import org.json.JSONObject

/**
 * MANA's non-device engine tools surfaced through the same Hydra policy as Android actions.
 *
 * The first Hermes-facing personal-data surface is deliberately narrow: only items explicitly
 * classified PUBLIC can be searched. Private diary, personal memory and raw skill templates are
 * not copied into an arbitrary Hermes/cloud context by default. Skills may be executed, but each
 * underlying step still re-enters Hydra and must have its own current grant.
 */
internal class ManaCoreCapabilityBridge(
    private val memory: ManaMemoryService,
    private val host: ManaCoreCapabilityHost,
    private val security: ManaSecurityService,
    private val hydra: ManaHydraRegistry
) {
    fun register() {
        registerTool(
            id = "memory.search_public",
            resource = "memory.public.read",
            action = SecurityAction.READ,
            description = "Search only MANA memories explicitly classified PUBLIC. Private and sensitive items are never returned.",
            execute = ::searchPublicMemory
        )
        registerTool(
            id = "memory.public_stats",
            resource = "memory.public.stats",
            action = SecurityAction.READ,
            description = "Return aggregate counts for PUBLIC MANA memory items, without revealing memory content.",
            execute = ::publicMemoryStats
        )
        registerTool(
            id = "skills.find",
            resource = "skills.catalog.read",
            action = SecurityAction.READ,
            description = "Find verified reusable MANA skills by query. Returns identifiers and summaries, not stored input templates.",
            execute = ::findSkills
        )
        registerTool(
            id = "skills.execute",
            resource = "skills.execute",
            action = SecurityAction.EXECUTE,
            description = "Execute an existing verified MANA skill. Every underlying operation is re-authorized separately by Hydra.",
            execute = ::executeSkill
        )
        registerTool(
            id = "engine.status",
            resource = "engine.status.read",
            action = SecurityAction.READ,
            description = "Read MANA Engine health and readiness metadata.",
            execute = { input ->
                require(input.isBlank() || input.trim() == "{}") { "engine.status takes no input." }
                host.engineStatus().toString()
            }
        )
        registerTool(
            id = "personality.snapshot",
            resource = "personality.state.read",
            action = SecurityAction.READ,
            description = "Read MANA's stored behavioral self-model: established preferences, goals and modeled affect metadata. This record is not proof of subjective consciousness.",
            execute = ::personalitySnapshot,
            grantByDefault = false
        )
        registerTool(
            id = "personality.reflections.read",
            resource = "personality.reflections.read",
            action = SecurityAction.READ,
            description = "Read recent private MANA reflection notes; a separate persistent owner grant is required.",
            execute = ::readPersonalityReflections,
            grantByDefault = false
        )
        registerTool(
            id = "personality.goal.add",
            resource = "personality.goals.write",
            action = SecurityAction.WRITE,
            description = "Add a goal to MANA's encrypted personality state. This records a goal but does not execute external actions.",
            execute = ::addPersonalityGoal,
            grantByDefault = false
        )
        registerTool(
            id = "personality.goal.complete",
            resource = "personality.goals.write",
            action = SecurityAction.WRITE,
            description = "Mark an existing MANA personal goal completed in encrypted personality state.",
            execute = ::completePersonalityGoal,
            grantByDefault = false
        )
    }

    private fun registerTool(
        id: String,
        resource: String,
        action: SecurityAction,
        description: String,
        execute: (String) -> String,
        grantByDefault: Boolean = true
    ) {
        hydra.register(object : ManaHydraTool {
            override val id = id
            override val capability = SecurityCapability(OWNER, resource, action)
            override fun execute(input: String): String = execute(input)
        })
        // These are MANA-owned read surfaces or a delegated executor whose underlying
        // tool calls are independently gated. No grant is added to any underlying tool.
        if (grantByDefault) {
            security.ensureGrant(SecurityGrant(SecurityCapability(OWNER, resource, action)))
        }
    }

    private fun personalitySnapshot(input: String): String {
        val params = parseInput(input)
        require(params.length() == 0) { "personality.snapshot takes no input." }
        return host.personalitySnapshot().toString()
    }

    private fun readPersonalityReflections(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("limit"))
        val limit = params.optInt("limit", 4)
        require(limit in 1..MAX_REFLECTION_RESULTS) {
            "personality.reflections.read limit must be between 1 and $MAX_REFLECTION_RESULTS."
        }
        val items = host.personalityReflections(limit)
        return JSONObject().put("items", items).put("count", items.length()).toString()
    }

    private fun addPersonalityGoal(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("description", "selfProposed"))
        val description = params.optString("description").trim()
        require(description.isNotBlank() && description.length <= MAX_GOAL_CHARS) {
            "personality.goal.add requires a description of 1 to $MAX_GOAL_CHARS characters."
        }
        require(!params.has("selfProposed") || params.opt("selfProposed") is Boolean) {
            "selfProposed must be a boolean."
        }
        return host.addPersonalityGoal(description, params.optBoolean("selfProposed", true)).toString()
    }

    private fun completePersonalityGoal(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("id"))
        val id = params.optString("id").trim()
        require(id.isNotBlank() && id.length <= 128) {
            "personality.goal.complete requires a valid goal id."
        }
        return host.completePersonalityGoal(id).toString()
    }

    private fun requireOnlyKeys(params: JSONObject, allowed: Set<String>) {
        val keys = params.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            require(key in allowed) { "Unsupported input field: $key" }
        }
    }

    private fun searchPublicMemory(input: String): String {
        val params = parseInput(input)
        val query = params.optString("query").trim()
        require(query.length <= MAX_QUERY_CHARS) { "Memory search query is too long." }
        val limit = params.optInt("limit", 10)
        require(limit in 1..MAX_RESULTS) { "Memory result limit must be between 1 and $MAX_RESULTS." }
        val result = JSONArray()
        memory.recall(query)
            .asSequence()
            .filter { it.sensitivity == DataSensitivity.PUBLIC }
            .take(limit)
            .forEach { item ->
                result.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("category", item.category)
                        .put("content", item.content)
                        .put("createdAt", item.createdAt.toString())
                        .put("pinned", item.pinned)
                )
            }
        return JSONObject().put("items", result).put("count", result.length()).toString()
    }

    private fun publicMemoryStats(input: String): String {
        val params = parseInput(input)
        require(params.length() == 0) { "memory.public_stats takes no input." }
        val publicCount = memory.recall().count { it.sensitivity == DataSensitivity.PUBLIC }
        return JSONObject()
            .put("publicMemoryItems", publicCount)
            .put("classification", "PUBLIC only")
            .toString()
    }

    private fun findSkills(input: String): String {
        val params = parseInput(input)
        val query = params.optString("query").trim()
        require(query.length in 2..MAX_QUERY_CHARS) { "skills.find requires a query of 2 to $MAX_QUERY_CHARS characters." }
        val limit = params.optInt("limit", 5)
        require(limit in 1..MAX_SKILL_RESULTS) { "Skill result limit must be between 1 and $MAX_SKILL_RESULTS." }
        return host.findSkills(query, limit).toString()
    }

    private fun executeSkill(input: String): String {
        val params = parseInput(input)
        val id = params.optString("skillId").trim()
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) { "skills.execute requires a valid skillId." }
        val variablesObject = params.optJSONObject("variables") ?: JSONObject()
        require(variablesObject.length() <= MAX_SKILL_VARIABLES) { "Too many skill variables." }
        val variables = linkedMapOf<String, String>()
        val keys = variablesObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = variablesObject.opt(key)
            require(value is String) { "Skill variables must be strings." }
            require(value.length <= MAX_SKILL_VARIABLE_CHARS) { "Skill variable is too long." }
            variables[key] = value
        }
        return host.executeSkill(id, variables).toString()
    }

    private fun parseInput(input: String): JSONObject {
        require(input.length <= MAX_INPUT_CHARS) { "MANA capability input is too large." }
        if (input.isBlank()) return JSONObject()
        return JSONObject(input)
    }

    private companion object {
        const val OWNER = "owner"
        const val MAX_QUERY_CHARS = 200
        const val MAX_RESULTS = 20
        const val MAX_SKILL_RESULTS = 10
        const val MAX_SKILL_VARIABLES = 24
        const val MAX_SKILL_VARIABLE_CHARS = 4_000
        const val MAX_INPUT_CHARS = 16_384
        const val MAX_GOAL_CHARS = 180
        const val MAX_REFLECTION_RESULTS = 4
    }
}

internal interface ManaCoreCapabilityHost {
    fun engineStatus(): JSONObject
    fun findSkills(query: String, limit: Int): JSONArray
    fun executeSkill(skillId: String, variables: Map<String, String>): JSONObject
    fun personalitySnapshot(): JSONObject
    fun personalityReflections(limit: Int): JSONArray
    fun addPersonalityGoal(description: String, selfProposed: Boolean): JSONObject
    fun completePersonalityGoal(id: String): JSONObject
}
