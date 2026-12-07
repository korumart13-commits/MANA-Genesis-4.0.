package com.mana.launcher

import org.json.JSONArray
import org.json.JSONObject

/** A completed invocation result from the canonical MANA Hydra registry. */
internal data class ManaMcpToolExecution(
    val success: Boolean,
    val output: String
)

/**
 * The MCP adapter sees the complete Hydra catalog. Authorization remains in Hydra;
 * listing a tool never grants it or bypasses Android's own permission checks.
 */
internal interface ManaMcpToolHost {
    fun registeredToolIds(): List<String>
    fun invokeTool(toolId: String, input: String): ManaMcpToolExecution
}

internal class ManaMcpProtocolException(
    val code: Int,
    override val message: String
) : Exception(message)

/**
 * MCP tools/list + tools/call endpoint for MANA's existing capability registry.
 *
 * This is the protocol dispatcher, not yet a standalone stdio process. Hermes ACP
 * process wiring must attach this dispatcher through the MANA-owned MCP transport.
 */
internal class ManaEngineMcpToolHost(
    private val engine: ManaEngineAndroidRuntime
) : ManaMcpToolHost {
    override fun registeredToolIds(): List<String> = engine.registeredToolIds()
    override fun invokeTool(toolId: String, input: String): ManaMcpToolExecution =
        engine.invokeTool(toolId, input)
}

internal class ManaMcpCapabilityServer(
    private val host: ManaMcpToolHost
) {
    companion object {
        fun fromEngine(engine: ManaEngineAndroidRuntime): ManaMcpCapabilityServer =
            ManaMcpCapabilityServer(ManaEngineMcpToolHost(engine))

        const val PROTOCOL_VERSION = "2025-03-26"
    }
    fun handle(method: String, params: JSONObject = JSONObject()): JSONObject = when (method) {
        "initialize" -> initialize()
        "notifications/initialized" -> JSONObject()
        "ping" -> JSONObject()
        "tools/list" -> listTools()
        "tools/call" -> callTool(params)
        else -> throw ManaMcpProtocolException(-32601, "MANA MCP method not found: $method")
    }

    private fun initialize(): JSONObject = JSONObject()
        .put("protocolVersion", PROTOCOL_VERSION)
        .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
        .put("serverInfo", JSONObject()
            .put("name", "mana-capabilities")
            .put("version", "4.0"))

    private fun listTools(): JSONObject {
        val tools = JSONArray()
        host.registeredToolIds().distinct().sorted().forEach { id ->
            tools.put(
                JSONObject()
                    .put("name", id)
                    .put("description", descriptionFor(id))
                    .put("inputSchema", inputSchemaFor(id))
            )
        }
        return JSONObject().put("tools", tools)
    }

    private fun callTool(params: JSONObject): JSONObject {
        val name = params.optString("name").take(128)
        if (name.isBlank()) throw ManaMcpProtocolException(-32602, "MCP tools/call requires a tool name")
        if (name !in host.registeredToolIds()) {
            throw ManaMcpProtocolException(-32602, "Unknown MANA capability: $name")
        }
        val arguments = params.optJSONObject("arguments")
            ?: throw ManaMcpProtocolException(-32602, "MCP tools/call requires an arguments object")
        val input = arguments.opt("input") as? String
            ?: throw ManaMcpProtocolException(-32602, "MANA capability input must be a string")

        val execution = try {
            host.invokeTool(name, input)
        } catch (error: Exception) {
            ManaMcpToolExecution(false, error.message ?: "MANA capability execution failed")
        }
        val content = JSONArray().put(
            JSONObject().put("type", "text").put("text", execution.output)
        )
        return JSONObject()
            .put("content", content)
            .put("isError", !execution.success)
    }

    private fun inputSchemaFor(toolId: String): JSONObject {
        val description = when (toolId) {
            "device.open_settings" -> "Settings panel: wifi, bluetooth, display, battery, sound, location, apps, accessibility or system."
            "device.open_url" -> "HTTP or HTTPS URL to open in the installed browser."
            "device.launch_app" -> "Installed Android application package name."
            "device.dial" -> "Phone number to place into the system dialer; this does not place a call."
            "device.compose_sms" -> "Use phone_number || message; opens the system message composer without sending."
            "device.open_camera" -> "Opens the installed camera application; no photo is taken automatically."
            "device.set_volume" -> "Audio stream and level, for example media 5, ring 3 or alarm 4."
            "device.set_brightness" -> "Screen brightness integer from 0 to 255; Android special access may be required."
            "contacts.lookup_phone" -> """JSON string: {"phone":"+358401234567"}. Looks up one supplied phone number locally and returns only a matched display name. Requires a separate MANA contacts.lookup owner grant AND Android READ_CONTACTS permission. The result is returned to this Hermes session; do not call unless the owner approved contact sharing with the current Hermes provider."""
            "life.tasks.list" -> """JSON string: {"includeCompleted":false,"limit":30}. Lists personal Life Manager tasks; requires separate owner grant."""
            "life.task.add" -> """JSON string: {"title":"task title","dueAt":"optional ISO-8601","requiresConfirmation":false}. Stores a task in encrypted Life Manager; requires separate owner grant."""
            "life.task.complete" -> """JSON string: {"id":"task-id"}. Completes a task only when it does not require owner confirmation; Hermes cannot approve confirmation-required tasks."""
            "receptionist.policy" -> "Empty input or {}. Returns current MANA Smart Receptionist policy only; this does not enable call screening or answer calls."
            "receptionist.assess_incoming_call" -> """JSON string: {"phone":"+358401234567"}. Checks one number against local contacts and returns a policy assessment. Requires receptionist.assessment.read, contacts.lookup and Android READ_CONTACTS. Does not answer, decline or record a call."""
            "memory.search_public" -> """JSON string: {"query":"optional search phrase","limit":10}. Returns ONLY memory explicitly classified PUBLIC; PERSONAL, SENSITIVE and SECRET entries are excluded."""
            "memory.public_stats" -> "Empty input or {}. Returns aggregate counts for PUBLIC memory only."
            "memory.search_personal" -> """JSON string: {"query":"optional phrase","limit":10}. Returns PERSONAL memory only; requires owner grant."""
            "memory.search_sensitive" -> """JSON string: {"query":"optional phrase","limit":10}. Returns SENSITIVE memory only; requires a separate owner grant. SECRET is never exposed."""
            "memory.remember_personal" -> """JSON string: {"category":"topic","content":"note","pinned":false,"expiresAt":"optional ISO-8601"}. Stores PERSONAL memory locally; requires owner grant."""
            "memory.remember_sensitive" -> """JSON string: {"category":"topic","content":"sensitive note"}. Stores SENSITIVE memory locally; requires a separate owner grant."""
            "diary.search" -> """JSON string: {"query":"optional phrase","limit":20}. Returns private Diary entries; separate owner grant required."""
            "diary.entry.create" -> """JSON string: {"title":"title","body":"entry body","tags":["MANA"]}. Creates a private encrypted Diary entry; owner grant required."""
            "diary.entry.update" -> """JSON string: {"id":"entry-id","title":"new title","body":"updated body","tags":["MANA"]}. Updates a private encrypted Diary entry; owner grant required."""
            "skills.find" -> """JSON string: {"query":"skill description","limit":5}. Returns verified skill IDs and summaries; does not reveal saved input templates."""
            "skills.execute" -> """JSON string: {"skillId":"verified_skill_id","variables":{"name":"value"}}. Every underlying step is independently re-authorized by MANA Hydra."""
            "engine.status" -> "Empty input or {}. Returns Engine readiness and health metadata."
            "personality.snapshot" -> "Empty input or {}. Returns established preferences, goals and modeled affect metadata from MANA's stored behavioral self-model; not proof of subjective consciousness."
            "personality.reflections.read" -> """JSON string: {"limit":4}. Returns recent private reflections; needs a separate owner grant."""
            "personality.goal.add" -> """JSON string: {"description":"goal text","selfProposed":true}. Writes one goal to encrypted personality state; needs owner grant."""
            "personality.goal.complete" -> """JSON string: {"id":"existing-goal-id"}. Marks an existing goal complete; needs owner grant."""
            else -> "Input string in the format documented by the MANA capability."
        }
        return JSONObject()
            .put("type", "object")
            .put("properties", JSONObject().put(
                "input",
                JSONObject().put("type", "string").put("description", description)
            ))
            .put("required", JSONArray().put("input"))
            .put("additionalProperties", false)
    }

    private fun descriptionFor(toolId: String): String = when (toolId) {
        "device.open_settings" -> "Open a supported Android settings panel."
        "device.open_url" -> "Open a validated HTTP or HTTPS link in the installed browser."
        "device.launch_app" -> "Launch an installed Android application."
        "device.dial" -> "Open the system dialer with a phone number; does not place a call."
        "device.compose_sms" -> "Prepare an SMS in the installed messaging app; does not send it."
        "device.open_camera" -> "Open the existing camera application without taking a photo."
        "device.set_volume" -> "Adjust a supported Android audio stream volume."
        "device.set_brightness" -> "Adjust Android screen brightness when special access is granted."
        "contacts.lookup_phone" -> "Resolve one supplied phone number to a local address-book display name. Requires owner grant plus Android READ_CONTACTS; sends the matched name into the active Hermes session."
        "life.tasks.list" -> "List MANA Life Manager tasks after a separate persistent owner grant."
        "life.task.add" -> "Add a personal task to the encrypted MANA Life Manager store after owner authorization."
        "life.task.complete" -> "Complete a normal Life Manager task; tasks marked for owner confirmation cannot be completed by Hermes."
        "receptionist.policy" -> "Read MANA Smart Receptionist policy defaults; does not activate call screening."
        "receptionist.assess_incoming_call" -> "Assess one incoming number against local contacts and configured policy. This is informational only and never answers or records calls."
        "memory.search_public" -> "Search MANA memory entries that the owner explicitly classified as PUBLIC. Private and sensitive entries are never returned."
        "memory.public_stats" -> "Read aggregate counts of PUBLIC MANA memory items without disclosing their contents."
        "memory.search_personal" -> "Search PERSONAL MANA memory after a separate persistent owner grant."
        "memory.search_sensitive" -> "Search SENSITIVE MANA memory after a separate persistent owner grant; SECRET entries are never exposed."
        "memory.remember_personal" -> "Store a PERSONAL entry locally in encrypted MANA memory after owner authorization."
        "memory.remember_sensitive" -> "Store a SENSITIVE entry locally in encrypted MANA memory after separate owner authorization."
        "diary.search" -> "Search private encrypted MANA Diary entries after owner authorization."
        "diary.entry.create" -> "Create a private MANA Diary entry in its dedicated encrypted store after owner authorization."
        "diary.entry.update" -> "Update a private MANA Diary entry in its dedicated encrypted store after owner authorization."
        "skills.find" -> "Find previously verified MANA skills by query, returning identifiers and summaries but not stored input templates."
        "skills.execute" -> "Execute a previously verified MANA skill through Shogun; Hydra rechecks every underlying capability grant."
        "engine.status" -> "Read MANA Engine health and readiness metadata."
        "personality.snapshot" -> "Read MANA's stored behavioral self-model after the owner grants access."
        "personality.reflections.read" -> "Read recent private MANA reflection notes after a separate owner grant."
        "personality.goal.add" -> "Add a self-development goal to MANA's encrypted personality state after owner authorization."
        "personality.goal.complete" -> "Mark a stored MANA personality goal completed after owner authorization."
        else -> "Invoke the registered MANA Hydra capability '$toolId' through MANA's permission and audit layer."
    }

}
