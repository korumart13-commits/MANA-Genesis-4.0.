package com.mana.agent

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class BridgeReply(val ok: Boolean, val code: Int, val message: String, val body: JSONObject? = null)

class BridgeClient(private val context: Context) {
    private val base = BridgeUrlPolicy.normalize(AgentPrefs.endpoint(context))
    private val token = AgentPrefs.token(context)

    fun health(): BridgeReply {
        val reply = request("GET", "/v1/agent/health")
        if (!reply.ok) return reply
        val protocol = reply.body?.optString("protocol", "") ?: ""
        val status = reply.body?.optString("status", "") ?: ""
        return if (protocol == "mana-agent/1" && status in setOf("ok", "ready")) {
            val brainReady = reply.body?.optBoolean("brain_ready", true) ?: false
            BridgeReply(true, reply.code,
                if (brainReady) "Соединение подтверждено; Brain готов."
                else "Соединение подтверждено; локальная модель ещё не готова.", reply.body)
        } else BridgeReply(false, reply.code, "Сервер ответил, но контракт mana-agent/1 не подтверждён.", reply.body)
    }

    fun claimTask(): BridgeReply {
        val allowed = org.json.JSONArray()
        AgentPrefs.allowedPackages(context).sorted().forEach { allowed.put(it) }
        val payload = JSONObject()
            .put("protocol", "mana-agent/1")
            .put("agent_version", "0.2.0")
            .put("automatic_actions_enabled", AgentPrefs.automaticActions(context))
            .put("share_observations", AgentPrefs.shareObservations(context))
            .put("foreground_package", ObservationStore.foregroundPackage)
            .put("observation_captured_at", ObservationStore.capturedAt)
            .put("allowed_packages", allowed)
        if (AgentPrefs.shareObservations(context)) {
            val observation = ObservationStore.snapshotForBrain()
            if (observation.isNotBlank()) payload.put("last_observation", observation)
        }
        return request("POST", "/v1/agent/tasks/claim", payload)
    }

    fun submitResult(taskId: String, status: String, summary: String, needsConfirmation: Boolean = false): BridgeReply {
        val safeId = Uri.encode(taskId)
        val payload = JSONObject()
            .put("protocol", "mana-agent/1")
            .put("task_id", taskId)
            .put("status", status)
            .put("summary", summary.take(1000))
            .put("evidence", org.json.JSONArray())
            .put("needs_user_confirmation", needsConfirmation)
        return request("POST", "/v1/agent/tasks/$safeId/result", payload)
    }

    fun submitObservation(text: String): BridgeReply {
        val payload = JSONObject()
            .put("protocol", "mana-agent/1")
            .put("kind", "screen_ocr")
            .put("observed_at", java.time.Instant.now().toString())
            .put("text", text.take(6000))
            .put("target_package", ObservationStore.foregroundPackage)
        return request("POST", "/v1/agent/observations", payload)
    }

    private fun request(method: String, path: String, payload: JSONObject? = null): BridgeReply {
        val policyError = BridgeUrlPolicy.validate(base)
        if (policyError != null) return BridgeReply(false, -1, policyError)
        if (token.isNullOrBlank()) return BridgeReply(false, -1, "Токен ещё не сохранён.")
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(URI(base + path).toASCIIString())
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 7000
                readTimeout = 9000
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", if (token.startsWith("Bearer ", true)) token else "Bearer $token")
                if (payload != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (payload != null) connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(1_000_000) }.orEmpty()
            val json = try { if (raw.isBlank()) JSONObject() else JSONObject(raw) } catch (_: Exception) { null }
            if (code in 200..299) BridgeReply(true, code, "HTTP $code", json)
            else BridgeReply(false, code, "Bridge вернул HTTP $code.", json)
        } catch (e: Exception) {
            BridgeReply(false, -1, "Не удалось связаться с Bridge: ${e.javaClass.simpleName}.")
        } finally {
            connection?.disconnect()
        }
    }
}
