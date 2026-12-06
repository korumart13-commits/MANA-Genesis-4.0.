package com.mana.launcher

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** ACP's JSON representation of an HTTP MCP server entry in session/new. */
internal data class HermesAcpMcpServerConfig(
    val name: String,
    val url: String,
    val headers: Map<String, String>
) {
    fun toJsonObject(): JSONObject {
        val headerArray = org.json.JSONArray()
        headers.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (key, value) ->
            headerArray.put(JSONObject().put("name", key).put("value", value))
        }
        return JSONObject()
            .put("name", name)
            .put("url", url)
            .put("headers", headerArray)
    }
}

/**
 * Loopback-only MCP Streamable HTTP endpoint for Hermes.
 *
 * It is owned by MANA's engine process. The endpoint binds only to 127.0.0.1,
 * uses an ephemeral port and per-process bearer token, validates Host/Origin,
 * and exposes the canonical MANA Hydra registry. No external network listener
 * or Android permission bypass is created.
 *
 * This implementation serves request/response JSON over HTTP POST. It is
 * stateless (no Mcp-Session-Id) and does not implement optional server SSE.
 */
internal class ManaMcpHttpServer(
    private val dispatcher: ManaMcpCapabilityServer,
    private val maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val random = SecureRandom()
    private val token = ByteArray(32).also(random::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }
    private val workers = ThreadPoolExecutor(
        2, 2, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue(32),
        daemonFactory("MANA-MCP-HTTP"),
        ThreadPoolExecutor.AbortPolicy()
    )
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var boundPort: Int = -1

    init {
        require(maxBodyBytes in 1_024..MAX_ALLOWED_BODY_BYTES) { "Invalid MCP HTTP body limit" }
    }

    @Synchronized
    fun start(): HermesAcpMcpServerConfig {
        check(!closed.get()) { "MANA MCP HTTP server is closed" }
        listener?.let { return configuration(it.localPort) }

        val socket = ServerSocket()
        socket.reuseAddress = false
        socket.bind(InetSocketAddress(InetAddress.getByName(LOOPBACK), 0), 16)
        socket.soTimeout = ACCEPT_TIMEOUT_MS
        listener = socket
        boundPort = socket.localPort

        acceptThread = daemonFactory("MANA-MCP-Accept").newThread {
            acceptLoop(socket)
        }.also { it.start() }

        return configuration(socket.localPort)
    }

    @Synchronized
    fun configuration(): HermesAcpMcpServerConfig {
        val socket = listener ?: error("MANA MCP HTTP server has not been started")
        check(!closed.get()) { "MANA MCP HTTP server is closed" }
        return configuration(socket.localPort)
    }

    private fun configuration(port: Int) = HermesAcpMcpServerConfig(
        name = SERVER_NAME,
        url = "http://$LOOPBACK:$port/mcp",
        headers = mapOf("Authorization" to "Bearer $token")
    )

    private fun acceptLoop(server: ServerSocket) {
        while (!closed.get()) {
            try {
                val client = server.accept()
                if (closed.get()) {
                    client.close()
                    break
                }
                activeSockets.add(client)
                try {
                    workers.execute { handleConnection(client) }
                } catch (_: Exception) {
                    activeSockets.remove(client)
                    runCatching { client.close() }
                }
            } catch (_: java.net.SocketTimeoutException) {
                // Periodically check the closed flag without keeping the service alive forever.
            } catch (_: SocketException) {
                if (!closed.get()) LOGGER.warning("MCP listener socket stopped unexpectedly")
                break
            } catch (error: Exception) {
                if (!closed.get()) LOGGER.log(java.util.logging.Level.WARNING, "MCP accept loop failed", error)
            }
        }
    }

    private fun handleConnection(socket: Socket) {
        try {
            socket.soTimeout = CLIENT_TIMEOUT_MS
            BufferedInputStream(socket.getInputStream()).use { input ->
                BufferedOutputStream(socket.getOutputStream()).use { output ->
                    val requestLine = readAsciiLine(input, MAX_REQUEST_LINE_BYTES)
                        ?: return
                    val requestParts = requestLine.split(' ', limit = 3)
                    if (requestParts.size != 3 || requestParts[2] != "HTTP/1.1") {
                        respond(output, 400, "Bad Request")
                        return
                    }
                    val method = requestParts[0]
                    val target = requestParts[1]
                    if (target != "/mcp") {
                        respond(output, 404, "Not Found")
                        return
                    }
                    if (method != "POST") {
                        respond(output, 405, "Method Not Allowed", allow = "POST")
                        return
                    }

                    val headers = readHeaders(input) ?: run {
                        respond(output, 400, "Bad Request")
                        return
                    }
                    if (headers["host"] != "$LOOPBACK:$boundPort") {
                        respond(output, 403, "Forbidden")
                        return
                    }
                    if (!validOrigin(headers["origin"], boundPort)) {
                        respond(output, 403, "Forbidden")
                        return
                    }
                    val authorization = headers["authorization"].orEmpty()
                    if (!constantTimeEquals("Bearer $token", authorization)) {
                        respond(output, 401, "Unauthorized")
                        return
                    }
                    if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                        respond(output, 411, "Length Required")
                        return
                    }
                    val contentType = headers["content-type"].orEmpty()
                        .substringBefore(';').trim().lowercase()
                    if (contentType != "application/json") {
                        respond(output, 415, "Unsupported Media Type")
                        return
                    }
                    val bodyLength = headers["content-length"]?.toIntOrNull()
                    if (bodyLength == null || bodyLength !in 2..maxBodyBytes) {
                        respond(output, 413, "Payload Too Large")
                        return
                    }

                    val protocolVersion = headers["mcp-protocol-version"]
                    if (protocolVersion != null && protocolVersion != ManaMcpCapabilityServer.PROTOCOL_VERSION) {
                        respondJsonError(
                            output,
                            400,
                            null,
                            -32000,
                            "Unsupported MCP protocol version"
                        )
                        return
                    }

                    val body = ByteArray(bodyLength)
                    try {
                        var offset = 0
                        while (offset < bodyLength) {
                            val count = input.read(body, offset, bodyLength - offset)
                            if (count < 0) throw java.io.EOFException("Truncated MCP request body")
                            offset += count
                        }
                    } catch (_: Exception) {
                        respond(output, 400, "Bad Request")
                        return
                    }
                    val request = try {
                        JSONObject(String(body, StandardCharsets.UTF_8))
                    } catch (_: Exception) {
                        respondJsonError(output, 400, null, -32700, "Parse error")
                        return
                    }
                    if (request.optString("jsonrpc") != "2.0" || request.optString("method").isBlank()) {
                        respondJsonError(output, 400, null, -32600, "Invalid JSON-RPC request")
                        return
                    }

                    val hasId = request.has("id") && request.opt("id") != JSONObject.NULL
                    if (!hasId) {
                        // MCP notifications do not receive JSON-RPC responses.
                        respond(output, 202, "Accepted")
                        return
                    }
                    val id = request.opt("id")
                    if (id !is String && id !is Number) {
                        respondJsonError(output, 400, null, -32600, "Invalid JSON-RPC request id")
                        return
                    }
                    val methodName = request.getString("method")
                    val params = request.optJSONObject("params") ?: JSONObject()
                    val response = try {
                        JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", id)
                            .put("result", dispatcher.handle(methodName, params))
                    } catch (error: ManaMcpProtocolException) {
                        JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", id)
                            .put(
                                "error",
                                JSONObject().put("code", error.code).put("message", error.message)
                            )
                    } catch (error: Exception) {
                        JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", id)
                            .put(
                                "error",
                                JSONObject().put("code", -32000)
                                    .put("message", error.message?.take(256) ?: "MANA MCP request failed")
                            )
                    }
                    respondJson(output, response)
                }
            }
        } catch (_: java.net.SocketTimeoutException) {
            // Drop idle or stalled clients; no long-running worker is retained.
        } catch (error: Exception) {
            if (!closed.get()) LOGGER.fine("MCP client connection ended: ${error.message}")
        } finally {
            activeSockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private fun readHeaders(input: BufferedInputStream): Map<String, String>? {
        val headers = linkedMapOf<String, String>()
        var total = 0
        while (true) {
            val line = readAsciiLine(input, MAX_HEADER_LINE_BYTES) ?: return null
            total += line.length
            if (total > MAX_HEADER_BYTES) return null
            if (line.isEmpty()) return headers
            val separator = line.indexOf(':')
            if (separator <= 0) return null
            val name = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            if (name.isBlank() || name in headers) return null
            headers[name] = value
        }
    }

    private fun readAsciiLine(input: BufferedInputStream, limit: Int): String? {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() <= limit) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else throw java.io.EOFException()
            if (value == '\n'.code) {
                val line = bytes.toByteArray()
                val length = if (line.lastOrNull() == '\r'.code.toByte()) line.size - 1 else line.size
                return String(line, 0, length, StandardCharsets.US_ASCII)
            }
            bytes.write(value)
        }
        throw IllegalArgumentException("HTTP line exceeds size limit")
    }

    private fun validOrigin(origin: String?, port: Int): Boolean {
        if (origin == null) return true
        return runCatching {
            val uri = URI(origin)
            uri.scheme == "http" &&
                uri.host == LOOPBACK &&
                (uri.port == port || (uri.port == -1 && port == 80)) &&
                uri.userInfo == null &&
                uri.path.isNullOrEmpty() &&
                uri.query == null &&
                uri.fragment == null
        }.getOrDefault(false)
    }

    private fun constantTimeEquals(expected: String, actual: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            actual.toByteArray(StandardCharsets.UTF_8)
        )

    private fun respondJson(output: BufferedOutputStream, body: JSONObject) {
        val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        writeResponse(output, 200, "OK", "application/json", bytes)
    }

    private fun respondJsonError(
        output: BufferedOutputStream,
        status: Int,
        id: Any?,
        code: Int,
        message: String
    ) {
        val error = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("error", JSONObject().put("code", code).put("message", message.take(256)))
        val bytes = error.toString().toByteArray(StandardCharsets.UTF_8)
        writeResponse(output, status, if (status == 400) "Bad Request" else "Error", "application/json", bytes)
    }

    private fun respond(
        output: BufferedOutputStream,
        status: Int,
        reason: String,
        allow: String? = null
    ) {
        writeResponse(output, status, reason, null, ByteArray(0), allow)
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        status: Int,
        reason: String,
        contentType: String?,
        body: ByteArray,
        allow: String? = null
    ) {
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            contentType?.let { append("Content-Type: ").append(it).append("; charset=utf-8\r\n") }
            allow?.let { append("Allow: ").append(it).append("\r\n") }
            append("\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        output.write(headers)
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { listener?.close() }
        listener = null
        activeSockets.toList().forEach { runCatching { it.close() } }
        activeSockets.clear()
        workers.shutdownNow()
        runCatching { workers.awaitTermination(2, TimeUnit.SECONDS) }
    }

    private fun daemonFactory(prefix: String) = ThreadFactory { task ->
        Thread(task, "$prefix-${THREAD_IDS.incrementAndGet()}").apply { isDaemon = true }
    }

    companion object {
        const val SERVER_NAME = "mana-capabilities"
        const val LOOPBACK = "127.0.0.1"
        const val DEFAULT_MAX_BODY_BYTES = 1_048_576
        const val MAX_ALLOWED_BODY_BYTES = 4_194_304
        private val LOGGER = java.util.logging.Logger.getLogger("MANA-MCP")
        private const val ACCEPT_TIMEOUT_MS = 1_000
        private const val CLIENT_TIMEOUT_MS = 8_000
        private const val MAX_REQUEST_LINE_BYTES = 8_192
        private const val MAX_HEADER_LINE_BYTES = 8_192
        private const val MAX_HEADER_BYTES = 16_384
        private val THREAD_IDS = java.util.concurrent.atomic.AtomicLong()
    }
}
