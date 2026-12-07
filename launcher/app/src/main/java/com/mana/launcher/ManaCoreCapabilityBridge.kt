package com.mana.launcher

import com.mana.os.core.DataSensitivity
import com.mana.os.core.ManaHydraCall
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaDiaryEntry
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaLifeTask
import com.mana.os.core.ManaSmartReceptionistPolicy
import com.mana.os.core.ManaCallDecision
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityAction
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import org.json.JSONArray
import org.json.JSONObject

/**
 * MANA's non-device engine tools surfaced through the same Hydra policy as Android actions.
 *
 * Personal data capabilities are individually classified and consent-gated. The public
 * memory tool returns only PUBLIC entries; personal/sensitive memory, Diary, personality and
 * Life Manager use separate owner grants. SECRET memory and destructive diary operations are
 * not exported to Hermes. Skill execution re-enters Hydra for every underlying operation.
 */
internal class ManaCoreCapabilityBridge(
    private val memory: ManaMemoryService,
    private val diary: ManaDiaryService,
    private val lifeManager: ManaLifeManagerService,
    private val receptionistPolicy: ManaSmartReceptionistPolicy,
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
            id = "memory.search_personal",
            resource = "memory.personal.read",
            action = SecurityAction.READ,
            description = "Search only PERSONAL MANA memory entries. Requires a separate owner grant; does not expose SENSITIVE or SECRET entries.",
            execute = ::searchPersonalMemory,
            grantByDefault = false
        )
        registerTool(
            id = "memory.search_sensitive",
            resource = "memory.sensitive.read",
            action = SecurityAction.READ,
            description = "Search only SENSITIVE MANA memory entries. Requires a separate explicit owner grant; SECRET entries remain excluded.",
            execute = ::searchSensitiveMemory,
            grantByDefault = false
        )
        registerTool(
            id = "memory.remember_personal",
            resource = "memory.personal.write",
            action = SecurityAction.WRITE,
            description = "Store a PERSONAL memory entry locally in encrypted MANA memory. Requires a separate owner grant.",
            execute = ::rememberPersonalMemory,
            grantByDefault = false
        )
        registerTool(
            id = "memory.remember_sensitive",
            resource = "memory.sensitive.write",
            action = SecurityAction.WRITE,
            description = "Store a SENSITIVE memory entry locally in encrypted MANA memory. Requires a separate owner grant.",
            execute = ::rememberSensitiveMemory,
            grantByDefault = false
        )
        registerTool(
            id = "diary.search",
            resource = "diary.entries.read",
            action = SecurityAction.READ,
            description = "Search private MANA Diary entries. Returns titles and body only after a separate persistent owner grant.",
            execute = ::searchDiary,
            grantByDefault = false
        )
        registerTool(
            id = "diary.entry.create",
            resource = "diary.entries.write",
            action = SecurityAction.WRITE,
            description = "Create a private MANA Diary entry in the dedicated encrypted diary store. Requires a separate owner grant.",
            execute = ::createDiaryEntry,
            grantByDefault = false
        )
        registerTool(
            id = "diary.entry.update",
            resource = "diary.entries.write",
            action = SecurityAction.WRITE,
            description = "Update an existing private MANA Diary entry in the dedicated encrypted diary store. Requires a separate owner grant.",
            execute = ::updateDiaryEntry,
            grantByDefault = false
        )

        registerTool(
            id = "life.tasks.list",
            resource = "life.tasks.read",
            action = SecurityAction.READ,
            description = "List personal Life Manager tasks. Requires a separate persistent owner grant.",
            execute = ::listLifeTasks,
            grantByDefault = false
        )
        registerTool(
            id = "life.task.add",
            resource = "life.tasks.write",
            action = SecurityAction.WRITE,
            description = "Add a personal task to MANA's encrypted Life Manager store. Requires a separate owner grant.",
            execute = ::addLifeTask,
            grantByDefault = false
        )
        registerTool(
            id = "life.task.complete",
            resource = "life.tasks.write",
            action = SecurityAction.WRITE,
            description = "Complete a Life Manager task only when it does not require owner confirmation. Hermes cannot approve confirmation-required tasks.",
            execute = ::completeLifeTask,
            grantByDefault = false
        )

        registerTool(
            id = "receptionist.policy",
            resource = "receptionist.policy.read",
            action = SecurityAction.READ,
            description = "Read MANA Smart Receptionist policy settings. This does not enable call screening or answer calls.",
            execute = ::readReceptionistPolicy,
            grantByDefault = false
        )
        registerTool(
            id = "receptionist.assess_incoming_call",
            resource = "receptionist.assessment.read",
            action = SecurityAction.READ,
            description = "Assess one incoming number against local contacts and the MANA receptionist policy. Requires separate contacts.lookup and Android READ_CONTACTS permissions; it never answers or records calls.",
            execute = ::assessIncomingCall,
            grantByDefault = false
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
        // Only baseline capabilities get first-run grants. Personal-data scopes and
        // write operations pass grantByDefault=false and remain denied until owner approval.
        // Delegated skill execution still re-authorizes every underlying Hydra operation.
        if (grantByDefault) {
            security.ensureGrant(SecurityGrant(SecurityCapability(OWNER, resource, action)))
        }
    }


    private fun searchMemoryBySensitivity(input: String, sensitivity: DataSensitivity): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("query", "limit"))
        val query = params.optString("query").trim()
        require(query.length <= MAX_QUERY_CHARS) { "Memory search query is too long." }
        val limit = params.optInt("limit", 10)
        require(limit in 1..MAX_RESULTS) { "Memory result limit must be between 1 and $MAX_RESULTS." }
        val items = memory.recall(query)
            .asSequence()
            .filter { it.sensitivity == sensitivity }
            .take(limit)
            .map(::memoryItemJson)
            .toList()
        return JSONObject().put("items", JSONArray(items)).put("count", items.size).toString()
    }

    private fun searchPersonalMemory(input: String): String =
        searchMemoryBySensitivity(input, DataSensitivity.PERSONAL)

    private fun searchSensitiveMemory(input: String): String =
        searchMemoryBySensitivity(input, DataSensitivity.SENSITIVE)

    private fun rememberPersonalMemory(input: String): String =
        rememberMemory(input, DataSensitivity.PERSONAL)

    private fun rememberSensitiveMemory(input: String): String =
        rememberMemory(input, DataSensitivity.SENSITIVE)

    private fun rememberMemory(input: String, sensitivity: DataSensitivity): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("category", "content", "pinned", "expiresAt"))
        val category = params.optString("category").trim()
        val content = params.optString("content").trim()
        require(category.isNotBlank() && category.length <= MAX_MEMORY_CATEGORY_CHARS) {
            "Memory category must contain 1 to $MAX_MEMORY_CATEGORY_CHARS characters."
        }
        require(content.isNotBlank() && content.length <= MAX_MEMORY_CONTENT_CHARS) {
            "Memory content must contain 1 to $MAX_MEMORY_CONTENT_CHARS characters."
        }
        require(!params.has("pinned") || params.opt("pinned") is Boolean) {
            "pinned must be a boolean."
        }
        val expiresAt = if (params.has("expiresAt")) {
            val value = params.opt("expiresAt")
            require(value is String) { "expiresAt must be an ISO-8601 string." }
            runCatching { java.time.Instant.parse(value) }
                .getOrElse { throw IllegalArgumentException("expiresAt must be a valid ISO-8601 instant.", it) }
                .also { require(it.isAfter(java.time.Instant.now())) { "expiresAt must be in the future." } }
        } else null
        val item = memory.remember(
            category = category,
            content = content,
            sensitivity = sensitivity,
            expiresAt = expiresAt,
            pinned = params.optBoolean("pinned", false)
        )
        return memoryItemJson(item).toString()
    }

    private fun memoryItemJson(item: com.mana.os.core.ManaMemoryItem): JSONObject =
        JSONObject()
            .put("id", item.id)
            .put("category", item.category)
            .put("content", item.content)
            .put("sensitivity", item.sensitivity.name)
            .put("createdAt", item.createdAt.toString())
            .put("expiresAt", item.expiresAt?.toString() ?: JSONObject.NULL)
            .put("pinned", item.pinned)

    private fun searchDiary(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("query", "limit"))
        val query = params.optString("query").trim()
        require(query.length <= MAX_DIARY_QUERY_CHARS) { "Diary search query is too long." }
        val limit = params.optInt("limit", 20)
        require(limit in 1..MAX_DIARY_RESULTS) {
            "Diary result limit must be between 1 and $MAX_DIARY_RESULTS."
        }
        val entries = diary.search(query).take(limit)
        val items = JSONArray()
        entries.forEach { items.put(diaryEntryJson(it)) }
        return JSONObject().put("items", items).put("count", items.length()).toString()
    }

    private fun createDiaryEntry(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("title", "body", "tags"))
        val title = params.optString("title").trim()
        val body = params.optString("body").trim()
        require(title.isNotBlank() && title.length <= MAX_DIARY_TEXT_CHARS) {
            "Diary title must contain 1 to $MAX_DIARY_TEXT_CHARS characters."
        }
        require(body.isNotBlank() && body.length <= MAX_DIARY_TEXT_CHARS) {
            "Diary body must contain 1 to $MAX_DIARY_TEXT_CHARS characters."
        }
        val entry = diary.create(title, body, parseTags(params.optJSONArray("tags")))
        return diaryEntryJson(entry).toString()
    }

    private fun updateDiaryEntry(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("id", "title", "body", "tags"))
        val id = params.optString("id").trim()
        val title = params.optString("title").trim()
        val body = params.optString("body").trim()
        require(id.isNotBlank() && id.length <= 128) { "Diary update requires an entry id." }
        require(title.isNotBlank() && title.length <= MAX_DIARY_TEXT_CHARS) {
            "Diary title must contain 1 to $MAX_DIARY_TEXT_CHARS characters."
        }
        require(body.isNotBlank() && body.length <= MAX_DIARY_TEXT_CHARS) {
            "Diary body must contain 1 to $MAX_DIARY_TEXT_CHARS characters."
        }
        val entry = diary.update(id, title, body, parseTags(params.optJSONArray("tags")))
        return diaryEntryJson(entry).toString()
    }

    private fun parseTags(tags: JSONArray?): Set<String> {
        if (tags == null) return emptySet()
        require(tags.length() <= MAX_DIARY_TAGS) { "Too many Diary tags." }
        val result = linkedSetOf<String>()
        for (index in 0 until tags.length()) {
            val value = tags.opt(index)
            require(value is String) { "Diary tags must be strings." }
            val tag = value.trim()
            require(tag.isNotBlank() && tag.length <= MAX_DIARY_TAG_CHARS) {
                "Diary tags must contain 1 to $MAX_DIARY_TAG_CHARS characters."
            }
            result += tag
        }
        return result
    }

    private fun diaryEntryJson(entry: ManaDiaryEntry): JSONObject =
        JSONObject()
            .put("id", entry.id)
            .put("title", entry.title)
            .put("body", entry.body)
            .put("tags", JSONArray(entry.tags.sorted()))
            .put("createdAt", entry.createdAt.toString())
            .put("updatedAt", entry.updatedAt.toString())


    private fun listLifeTasks(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("includeCompleted", "limit"))
        require(!params.has("includeCompleted") || params.opt("includeCompleted") is Boolean) {
            "includeCompleted must be a boolean."
        }
        val limit = params.optInt("limit", 30)
        require(limit in 1..MAX_LIFE_TASK_RESULTS) {
            "Life task list limit must be between 1 and $MAX_LIFE_TASK_RESULTS."
        }
        val tasks = lifeManager.list(params.optBoolean("includeCompleted", false)).take(limit)
        val items = JSONArray()
        tasks.forEach { items.put(lifeTaskJson(it)) }
        return JSONObject().put("items", items).put("count", items.length()).toString()
    }

    private fun addLifeTask(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("title", "dueAt", "requiresConfirmation"))
        val title = params.optString("title").trim()
        require(title.isNotBlank() && title.length <= MAX_LIFE_TASK_TITLE_CHARS) {
            "Life task title must contain 1 to $MAX_LIFE_TASK_TITLE_CHARS characters."
        }
        require(!params.has("requiresConfirmation") || params.opt("requiresConfirmation") is Boolean) {
            "requiresConfirmation must be a boolean."
        }
        val dueAt = if (params.has("dueAt")) {
            val value = params.opt("dueAt")
            require(value is String) { "dueAt must be an ISO-8601 string." }
            runCatching { java.time.Instant.parse(value) }
                .getOrElse { throw IllegalArgumentException("dueAt must be a valid ISO-8601 instant.", it) }
        } else null
        val task = lifeManager.add(
            title = title,
            dueAt = dueAt,
            requiresConfirmation = params.optBoolean("requiresConfirmation", false)
        )
        return lifeTaskJson(task).toString()
    }

    private fun completeLifeTask(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("id"))
        val id = params.optString("id").trim()
        require(id.isNotBlank() && id.length <= 128) {
            "life.task.complete requires a valid task id."
        }
        // Never translate a model-authored tool call into owner approval.
        val task = lifeManager.complete(id, approvedByUser = false)
        return lifeTaskJson(task).toString()
    }

    private fun lifeTaskJson(task: ManaLifeTask): JSONObject =
        JSONObject()
            .put("id", task.id)
            .put("title", task.title)
            .put("dueAt", task.dueAt?.toString() ?: JSONObject.NULL)
            .put("completed", task.completed)
            .put("requiresConfirmation", task.requiresConfirmation)


    private fun readReceptionistPolicy(input: String): String {
        val params = parseInput(input)
        require(params.length() == 0) { "receptionist.policy takes no input." }
        val settings = receptionistPolicy.settings
        return JSONObject()
            .put("personality", settings.personality)
            .put("delaySeconds", settings.autoAnswerDelay.seconds)
            .put("summarizeCalls", settings.summarizeCalls)
            .put("handleUnknownNumbers", settings.handleUnknownNumbers)
            .put("mode", "policy_only")
            .put("callScreeningActive", false)
            .put("autoAnswerEnabled", false)
            .put("recordingEnabled", false)
            .put("requiresOwnerConsent", true)
            .toString()
    }

    private fun assessIncomingCall(input: String): String {
        val params = parseInput(input)
        requireOnlyKeys(params, setOf("phone"))
        require(params.opt("phone") is String) { "Incoming phone number must be a string." }
        val phone = params.optString("phone").trim()
        require(phone.length in 5..32 && phone.matches(Regex("[+0-9() .-]{5,32}"))) {
            "receptionist.assess_incoming_call requires one valid phone number."
        }
        // This nested Hydra invocation independently requires contacts.lookup and
        // Android READ_CONTACTS; the matched name/number never leaves this assessment.
        val contactResult = JSONObject(
            hydra.invoke(
                ManaHydraCall(
                    toolId = "contacts.lookup_phone",
                    principal = OWNER,
                    input = JSONObject().put("phone", phone).toString(),
                    sensitivity = DataSensitivity.SENSITIVE
                )
            ).output
        )
        val known = contactResult.optBoolean("found", false)
        val decision: ManaCallDecision = receptionistPolicy.onIncomingCall(known)
        return JSONObject()
            .put("callerKnown", known)
            .put("unknownCaller", decision.unknownCaller)
            .put("delaySeconds", decision.delay.seconds)
            .put("offerSummary", decision.offerSummary)
            .put("requiresOwnerConsent", decision.requiresOwnerConsent)
            .put("callScreeningActive", false)
            .put("automationPerformed", false)
            .put("recordingStarted", false)
            .put("note", "Policy assessment only. No call was answered, declined, recorded or altered.")
            .toString()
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
        const val MAX_MEMORY_CATEGORY_CHARS = 256
        const val MAX_MEMORY_CONTENT_CHARS = 4_000
        const val MAX_DIARY_QUERY_CHARS = 200
        const val MAX_DIARY_RESULTS = 50
        const val MAX_DIARY_TEXT_CHARS = 10_000
        const val MAX_DIARY_TAGS = 32
        const val MAX_DIARY_TAG_CHARS = 256
        const val MAX_LIFE_TASK_RESULTS = 100
        const val MAX_LIFE_TASK_TITLE_CHARS = 180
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
