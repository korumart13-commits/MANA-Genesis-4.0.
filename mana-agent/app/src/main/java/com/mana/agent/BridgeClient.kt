package com.mana.agent

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant

data class BridgeReply(
    val ok: Boolean,
    val code: Int,
    val message: String,
    val body: JSONObject? = null
)

class BridgeClient(private val context: Context) {
    fun health(): BridgeReply {
        val reply = request("GET", "/v1/agent/health")
        val protocol = reply.body?.optString("protocol")
        val status = reply.body?.optString("status")
        return if (protocol == "mana-agent/1" && status in setOf("ok", "ready")) {
            val brainReady = reply.body?.optBoolean("brain_ready", true) ?: false
            BridgeReply(
                true,
                reply.code,
                if (brainReady) "Соединение подтверждено; Brain готов."
                else "Соединение подтверждено; локальная модель ещё не готова.",
                reply.body
            )
        } else {
            BridgeReply(false, reply.code,
                reply.body?.optString("error")?.takeIf { !it.isNullOrBlank() }
                    ?: "Сервер не подтвердил контракт mana-agent/1.", reply.body)
        }
    }

    fun claimTask(): BridgeReply {
        val allowed = JSONArray()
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
        return request("POST", "/v1/agent/tasks/claim", payload, readTimeoutMs = 90_000)
    }

    fun submitObservation(text: String): BridgeReply {
        val payload = JSONObject()
            .put("protocol", "mana-agent/1")
            .put("kind", "screen_ocr")
            .put("observed_at", Instant.now().toString())
            .put("text", text.take(6000))
            .put("target_package", ObservationStore.foregroundPackage)
        return request("POST", "/v1/agent/observations", payload)
    }

    fun submitResult(taskId: String, status: String, summary: String): BridgeReply {
        val payload = JSONObject()
            .put("protocol", "mana-agent/1")
            .put("task_id", taskId)
            .put("status", status)
            .put("summary", summary.take(1000))
            .put("evidence", JSONArray())
            .put("needs_user_confirmation", false)
        return request("POST", "/v1/agent/tasks/${Uri.encode(taskId)}/result", payload)
    }

    private fun request(
        method: String,
        path: String,
        payload: JSONObject? = null,
        readTimeoutMs: Int = 15_000
    ): BridgeReply {
        val base = AgentPrefs.endpoint(context).trimEnd('/')
        val token = AgentPrefs.token(context)
        if (base.isBlank() || token.isNullOrBlank()) {
            return BridgeReply(false, -1, "Не настроены адрес или токен MANA Bridge.")
        }
        var connection: HttpURLConnection? = null
        return try {
            val uri = URI(base + path)
            connection = URL(uri.toASCIIString()).openConnection() as HttpURLConnection
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", if (token.startsWith("Bearer ")) token else "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bodyText = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(2048)
                while (out.length < 65_536) {
                    val count = reader.read(buffer, 0, minOf(buffer.size, 65_536 - out.length))
                    if (count < 0) break
                    out.append(buffer, 0, count)
                }
                out.toString()
            }.orEmpty()
            val body = if (bodyText.isNotBlank()) runCatching { JSONObject(bodyText) }.getOrNull() else null
            val ok = code in 200..299
            val message = if (ok) "OK" else body?.optString("error")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
            BridgeReply(ok, code, message, body)
        } catch (error: Exception) {
            BridgeReply(false, -1, error.javaClass.simpleName.ifBlank { "Connection error" })
        } finally {
            connection?.disconnect()
        }
    }
}
