package com.mana.launcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Bounded JSON-RPC 2.0 stdio transport used by the ACP client.
 *
 * It owns framing and request correlation only. It does not start Hermes, grant
 * permissions, or expose Android APIs. stdout is protocol-only; diagnostics
 * must be sent to a separate stderr channel by the process owner.
 */
internal class HermesAcpStdioTransport(
    input: InputStream,
    output: OutputStream,
    private val onNotification: suspend (String, JSONObject) -> Unit = { _, _ -> },
    onServerRequest: suspend (String, JSONObject) -> JSONObject = { _, _ ->
        JSONObject().put("outcome", JSONObject().put("outcome", "cancelled"))
    },
    private val onFailure: suspend (Exception) -> Unit = {},
    private val maxFrameBytes: Int = DEFAULT_MAX_FRAME_BYTES
) : Closeable {
    private val reader = BufferedInputStream(input)
    private val writer = BufferedOutputStream(output)
    private val writeLock = Any()
    private val nextId = AtomicLong(1L)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val notificationHandlers = CopyOnWriteArrayList<suspend (String, JSONObject) -> Unit>().apply {
        add(onNotification)
    }
    @Volatile private var serverRequestHandler: suspend (String, JSONObject) -> JSONObject = onServerRequest
    @Volatile private var readerJob: Job? = null
    @Volatile private var closed = false

    init {
        require(maxFrameBytes in 1_024..MAX_ALLOWED_FRAME_BYTES) { "Invalid ACP frame limit" }
    }

    fun start(scope: CoroutineScope) {
        check(!closed) { "ACP transport is closed" }
        check(readerJob == null) { "ACP reader already started" }
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                while (!closed) {
                    val line = readFrame() ?: throw EOFException("Hermes ACP process closed stdout")
                    val message = JSONObject(line)
                    requireJsonRpcEnvelope(message)
                    if (message.has("method")) {
                        val method = message.getString("method")
                        val params = message.optJSONObject("params") ?: JSONObject()
                        if (message.has("id")) {
                            launch { handleServerRequest(message) }
                        } else {
                            notificationHandlers.forEach { handler -> handler(method, params) }
                        }
                    } else {
                        val id = (message.get("id") as Number).toLong()
                        val waiter = pending.remove(id) ?: continue
                        if (message.has("error")) {
                            waiter.completeExceptionally(
                                HermesAcpProtocolException(message.getJSONObject("error"))
                            )
                        } else {
                            waiter.complete(message.getJSONObject("result"))
                        }
                    }
                }
            } catch (error: Exception) {
                if (!closed) {
                    failPending(error)
                    try {
                        onFailure(error)
                    } catch (_: Exception) {
                        // Failure reporting must never crash the transport reader.
                    }
                }
            }
        }
    }

    fun addNotificationHandler(handler: suspend (String, JSONObject) -> Unit) {
        check(!closed) { "ACP transport is closed" }
        notificationHandlers.add(handler)
    }

    fun setServerRequestHandler(handler: suspend (String, JSONObject) -> JSONObject) {
        check(!closed) { "ACP transport is closed" }
        serverRequestHandler = handler
    }

    suspend fun request(
        method: String,
        params: JSONObject = JSONObject(),
        timeoutMillis: Long = DEFAULT_REQUEST_TIMEOUT_MS
    ): JSONObject {
        require(method.matches(Regex("[A-Za-z0-9_./-]{1,128}"))) { "Invalid ACP method" }
        require(timeoutMillis in 1L..MAX_REQUEST_TIMEOUT_MS) { "Invalid ACP timeout" }
        check(!closed) { "ACP transport is closed" }
        check(readerJob != null) { "ACP transport has not been started" }
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<JSONObject>()
        check(pending.putIfAbsent(id, deferred) == null) { "ACP request ID collision" }
        try {
            writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
            return withTimeout(timeoutMillis) { deferred.await() }
        } catch (timeout: TimeoutCancellationException) {
            throw HermesAcpProtocolException("ACP request timed out: $method")
        } finally {
            pending.remove(id)
        }
    }

    fun notify(method: String, params: JSONObject = JSONObject()) {
        require(method.matches(Regex("[A-Za-z0-9_./-]{1,128}"))) { "Invalid ACP method" }
        check(!closed) { "ACP transport is closed" }
        writeMessage(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    private fun requireJsonRpcEnvelope(message: JSONObject) {
        if (message.opt("jsonrpc") != "2.0") {
            throw HermesAcpProtocolException("Inbound ACP frame is not JSON-RPC 2.0")
        }
        val hasMethod = message.has("method")
        val hasResult = message.has("result")
        val hasError = message.has("error")
        if (hasMethod) {
            val method = message.opt("method")
            if (method !is String || method.isBlank() || method.length > 128) {
                throw HermesAcpProtocolException("Inbound ACP method is invalid")
            }
            if (hasResult || hasError) {
                throw HermesAcpProtocolException("ACP request/notification cannot contain result or error")
            }
            if (message.has("id") && !isValidRpcId(message.opt("id"))) {
                throw HermesAcpProtocolException("Inbound ACP request ID is invalid")
            }
            val params = message.opt("params")
            if (params != null && params !is JSONObject) {
                throw HermesAcpProtocolException("Inbound ACP params must be a JSON object")
            }
        } else {
            if (!message.has("id") || hasResult == hasError) {
                throw HermesAcpProtocolException("Inbound ACP response envelope is invalid")
            }
            val id = message.opt("id")
            if (id !is Number || !isIntegralRpcNumber(id)) {
                throw HermesAcpProtocolException("Inbound ACP response ID is invalid")
            }
            if (hasResult && message.opt("result") !is JSONObject) {
                throw HermesAcpProtocolException("Inbound ACP result must be a JSON object")
            }
            if (hasError && message.opt("error") !is JSONObject) {
                throw HermesAcpProtocolException("Inbound ACP error must be a JSON object")
            }
        }
    }

    private fun isValidRpcId(value: Any?): Boolean = when (value) {
        is String -> value.isNotBlank() && value.length <= 128
        is Number -> isIntegralRpcNumber(value)
        else -> false
    }

    private fun isIntegralRpcNumber(value: Number): Boolean {
        val doubleValue = value.toDouble()
        return doubleValue.isFinite() &&
            doubleValue >= 0.0 &&
            doubleValue <= Long.MAX_VALUE.toDouble() &&
            doubleValue % 1.0 == 0.0
    }

    private suspend fun handleServerRequest(message: JSONObject) {
        val id = message.opt("id")
        val method = message.optString("method")
        val params = message.optJSONObject("params") ?: JSONObject()
        val response = try {
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", serverRequestHandler(method, params))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                "error", JSONObject().put("code", -32000)
                    .put("message", error.message?.take(256) ?: "MANA client request failed")
            )
        }
        writeMessage(response)
    }

    private fun readFrame(): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val value = reader.read()
            if (value == -1) {
                if (bytes.size() == 0) return null
                throw EOFException("Truncated ACP JSON-RPC frame")
            }
            if (value == 10) break
            if (value != 13) {
                if (bytes.size() >= maxFrameBytes) throw HermesAcpProtocolException("ACP frame exceeds size limit")
                bytes.write(value)
            }
        }
        if (bytes.size() == 0) throw HermesAcpProtocolException("Empty ACP frame")
        return bytes.toString(StandardCharsets.UTF_8.name())
    }

    private fun writeMessage(message: JSONObject) {
        val bytes = message.toString().toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > maxFrameBytes) throw HermesAcpProtocolException("Outgoing ACP frame exceeds size limit")
        synchronized(writeLock) {
            check(!closed) { "ACP transport is closed" }
            writer.write(bytes)
            writer.write('\n'.code)
            writer.flush()
        }
    }

    private fun failPending(error: Exception) {
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }

    override fun close() {
        if (closed) return
        closed = true
        readerJob?.cancel()
        failPending(EOFException("ACP transport closed"))
        runCatching { writer.flush() }
        runCatching { reader.close() }
        runCatching { writer.close() }
    }

    companion object {
        const val DEFAULT_MAX_FRAME_BYTES = 1_048_576
        const val MAX_ALLOWED_FRAME_BYTES = 4_194_304
        const val DEFAULT_REQUEST_TIMEOUT_MS = 30_000L
        const val MAX_REQUEST_TIMEOUT_MS = 120_000L
    }
}

internal class HermesAcpProtocolException : Exception {
    constructor(message: String) : super(message)
    constructor(error: JSONObject) : super(
        "Hermes ACP error ${error.optInt("code", -1)}: ${error.optString("message", "Unknown error").take(256)}"
    )
}

/**
 * Small ACP lifecycle facade. Session prompts are submitted as ACP content blocks;
 * the canonical MANA memory remains outside the Hermes transcript.
 */
internal data class HermesAcpPromptResult(
    val response: JSONObject,
    val assistantText: String,
    val textTruncated: Boolean
)

internal class HermesAcpClient(
    private val transport: HermesAcpStdioTransport,
    private val onSessionUpdate: suspend (HermesAcpSessionUpdate) -> Unit = {},
    permissionHandler: HermesAcpPermissionHandler? = null
) {
    private data class PromptCapture(
        val sessionId: String,
        val text: StringBuilder = StringBuilder(),
        var truncated: Boolean = false
    )

    private val promptMutex = Mutex()
    private val captureLock = Any()
    @Volatile private var activePromptCapture: PromptCapture? = null

    init {
        permissionHandler?.let { handler -> transport.setServerRequestHandler(handler::handle) }
        transport.addNotificationHandler { method, params ->
            if (method == "session/update") {
                val update = HermesAcpSessionUpdateMapper.parse(params)
                if (update is HermesAcpSessionUpdate.MessageChunk) {
                    synchronized(captureLock) {
                        val capture = activePromptCapture
                        if (capture != null && params.optString("sessionId") == capture.sessionId) {
                            val remaining = MAX_CAPTURED_ASSISTANT_TEXT_CHARS - capture.text.length
                            if (remaining > 0) capture.text.append(update.text.take(remaining))
                            if (update.text.length > remaining.coerceAtLeast(0)) capture.truncated = true
                        }
                    }
                }
                update?.let { onSessionUpdate(it) }
            }
        }
    }
    suspend fun initialize(): JSONObject = transport.request(
        "initialize",
        JSONObject()
            .put("protocolVersion", 1)
            .put("clientInfo", JSONObject().put("name", "MANA").put("version", "4.0"))
            .put("clientCapabilities", JSONObject())
    )

    /**
     * Create a Hermes session with the running MANA Engine's authenticated MCP endpoint attached.
     * This is the single supported path for exposing MANA Hydra tools to a Hermes session.
     */
    suspend fun newManaSession(cwd: String): String {
        val manaServer = ManaEngineProcessOwner.hermesMcpServerConfig()
        return newSession(cwd, listOf(manaServer))
    }

    suspend fun newSession(
        cwd: String,
        mcpServers: List<HermesAcpMcpServerConfig> = emptyList()
    ): String {
        require(cwd.isNotBlank() && cwd.length <= 4_096) { "Invalid ACP working directory" }
        require(mcpServers.map { it.name }.distinct().size == mcpServers.size) {
            "ACP MCP server names must be unique"
        }
        val serverConfigs = org.json.JSONArray()
        mcpServers.forEach { config ->
            require(config.name.isNotBlank() && config.name.length <= 128) { "Invalid ACP MCP server name" }
            require(config.url.length in 1..2_048) { "Invalid ACP MCP server URL" }
            serverConfigs.put(config.toJsonObject())
        }
        val result = transport.request(
            "session/new",
            JSONObject().put("cwd", cwd).put("mcpServers", serverConfigs)
        )
        return result.optString("sessionId").takeIf { it.isNotBlank() }
            ?: throw HermesAcpProtocolException("Hermes ACP returned no sessionId")
    }

    suspend fun prompt(sessionId: String, text: String): JSONObject =
        promptWithCapturedText(sessionId, text).response

    /**
     * Captures only assistant message chunks for this prompt/session. Thought chunks and
     * other sessions are excluded. MANA Brain can then own final synthesis instead of
     * presenting Hermes' unverified draft as the final MANA response.
     */
    suspend fun promptWithCapturedText(sessionId: String, text: String): HermesAcpPromptResult =
        promptMutex.withLock {
            require(sessionId.isNotBlank() && sessionId.length <= 256) { "Invalid ACP session ID" }
            require(text.isNotBlank() && text.length <= 128 * 1024) { "Invalid ACP prompt" }
            val capture = PromptCapture(sessionId)
            synchronized(captureLock) { activePromptCapture = capture }
            try {
                val blocks = org.json.JSONArray().put(
                    JSONObject().put("type", "text").put("text", text)
                )
                val response = transport.request(
                    "session/prompt",
                    JSONObject().put("sessionId", sessionId).put("prompt", blocks),
                    timeoutMillis = HermesAcpStdioTransport.MAX_REQUEST_TIMEOUT_MS
                )
                val captured = synchronized(captureLock) {
                    HermesAcpPromptResult(response, capture.text.toString(), capture.truncated)
                }
                captured
            } finally {
                synchronized(captureLock) {
                    if (activePromptCapture === capture) activePromptCapture = null
                }
            }
        }

    fun cancel(sessionId: String) {
        require(sessionId.isNotBlank() && sessionId.length <= 256) { "Invalid ACP session ID" }
        transport.notify("session/cancel", JSONObject().put("sessionId", sessionId))
    }

    private companion object {
        const val MAX_CAPTURED_ASSISTANT_TEXT_CHARS = 64 * 1024
    }
}
