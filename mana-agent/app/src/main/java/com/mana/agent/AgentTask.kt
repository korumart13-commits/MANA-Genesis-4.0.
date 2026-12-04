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
            if (!id.matches(Regex("[A-Za-z0-9._~-]{1,128}")) || goal.length > 1000) return null
            val expiryText = source.optString("expires_at", "")
            if (expiryText.isBlank()) return null
            val expiry = try { Instant.parse(expiryText) } catch (_: Exception) { return null }
            val now = Instant.now()
            if (expiry.isBefore(now) || expiry.isAfter(now.plusSeconds(10 * 60))) return null
            val issuedText = source.optString("issued_at", "")
            val issued = try { Instant.parse(issuedText) } catch (_: Exception) { return null }
            if (issued.isAfter(now.plusSeconds(30)) || expiry.isBefore(issued)) return null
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
