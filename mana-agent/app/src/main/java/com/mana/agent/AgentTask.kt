package com.mana.agent

import org.json.JSONObject
import java.time.Instant

data class AgentTask(
    val id: String,
    val goal: String,
    val action: String,
    val targetPackage: String,
    val targetText: String,
    val expiresAt: Instant?,
    val requiresConfirmation: Boolean
) {
    companion object {
        fun parse(envelope: JSONObject): AgentTask? {
            if (envelope.optString("protocol") != "mana-agent/1") return null
            val source = envelope.optJSONObject("task") ?: envelope
            val id = source.optString("task_id", "")
            val goal = source.optString("goal", "")
            val action = source.optString("action", "status_report")
            if (id.isBlank() || id.length > 128 || goal.length > 1000) return null
            val expiry = source.optString("expires_at", "").takeIf { it.isNotBlank() }?.let {
                try { Instant.parse(it) } catch (_: Exception) { return null }
            }
            if (expiry != null && expiry.isBefore(Instant.now())) return null
            return AgentTask(
                id = id,
                goal = goal,
                action = action,
                targetPackage = source.optString("target_package", ""),
                targetText = source.optString("target_text", "").take(160),
                expiresAt = expiry,
                requiresConfirmation = source.optBoolean("requires_confirmation", true)
            )
        }
    }
}
