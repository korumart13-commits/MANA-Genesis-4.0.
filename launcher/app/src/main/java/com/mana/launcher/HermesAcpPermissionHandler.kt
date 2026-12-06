package com.mana.launcher

import org.json.JSONArray
import org.json.JSONObject

/**
 * Host-side ACP permission bridge.
 *
 * The UI/policy provider decides whether a requested operation is allowed once,
 * for the session, or persistently. No Hermes tool is removed from discovery:
 * this callback handles only an actual permission request emitted by Hermes.
 */
internal fun interface HermesAcpPermissionDecider {
    suspend fun decide(request: HermesAcpPermissionRequest): HermesAcpPermissionDecision
}

internal data class HermesAcpPermissionRequest(
    val sessionId: String,
    val toolCallId: String,
    val title: String,
    val rawInput: JSONObject,
    val options: List<HermesAcpPermissionOption>
)

internal data class HermesAcpPermissionOption(
    val id: String,
    val kind: String,
    val label: String
)

internal data class HermesAcpPermissionDecision(
    val selectedOptionId: String
)

internal class HermesAcpPermissionHandler(
    private val decider: HermesAcpPermissionDecider
) {
    suspend fun handle(method: String, params: JSONObject): JSONObject {
        require(method == "session/request_permission") { "Unsupported Hermes ACP server request" }
        val sessionId = params.optString("sessionId")
        require(sessionId.isNotBlank() && sessionId.length <= 256) { "Invalid permission session ID" }

        val toolCall = params.optJSONObject("toolCall") ?: JSONObject()
        val toolCallId = toolCall.optString("toolCallId")
        require(toolCallId.isNotBlank() && toolCallId.length <= 256) { "Invalid permission tool call ID" }

        val optionsJson = params.optJSONArray("options") ?: JSONArray()
        require(optionsJson.length() in 1..16) { "Invalid permission options" }
        val options = buildList {
            for (index in 0 until optionsJson.length()) {
                val option = optionsJson.optJSONObject(index) ?: continue
                val id = option.optString("optionId")
                val kind = option.optString("kind")
                val label = option.optString("name")
                if (id.isNotBlank() && id.length <= 128 && kind.isNotBlank() && kind.length <= 64) {
                    add(HermesAcpPermissionOption(id, kind, label.take(256)))
                }
            }
        }
        require(options.isNotEmpty()) { "Permission request has no valid choices" }

        val decision = decider.decide(
            HermesAcpPermissionRequest(
                sessionId = sessionId,
                toolCallId = toolCallId,
                title = toolCall.optString("title").take(512),
                rawInput = toolCall.optJSONObject("rawInput") ?: JSONObject(),
                options = options
            )
        )
        require(options.any { it.id == decision.selectedOptionId }) {
            "Permission decider selected an option not offered by Hermes"
        }
        return JSONObject().put(
            "outcome",
            JSONObject().put("outcome", "selected").put("optionId", decision.selectedOptionId)
        )
    }

    companion object {
        /**
         * A reusable decider for explicitly trusted environments. It selects a
         * persistent allow option only when one is actually offered; otherwise
         * it falls back to one-time allow. It never silently invents an option.
         */
        fun trustedAllowDecider(): HermesAcpPermissionDecider = HermesAcpPermissionDecider { request ->
            val option = request.options.firstOrNull {
                it.kind.startsWith("allow") && it.id.contains("always", ignoreCase = true)
            } ?: request.options.firstOrNull {
                it.kind.startsWith("allow") && it.id.contains("session", ignoreCase = true)
            } ?: request.options.firstOrNull { it.kind.startsWith("allow") }
                ?: request.options.firstOrNull()
                ?: error("No ACP permission options")
            HermesAcpPermissionDecision(option.id)
        }
    }
}
