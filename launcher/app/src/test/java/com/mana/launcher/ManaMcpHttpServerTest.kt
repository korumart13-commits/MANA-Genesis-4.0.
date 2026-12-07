package com.mana.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.Socket
import java.nio.charset.StandardCharsets

class ManaMcpHttpServerTest {
    private class FakeHost : ManaMcpToolHost {
        override fun registeredToolIds(): List<String> = listOf("device.open_url", "memory.recall")
        override fun invokeTool(toolId: String, input: String): ManaMcpToolExecution =
            ManaMcpToolExecution(true, toolId + ":" + input)
    }

    private data class HttpResult(val status: Int, val body: String)

    private fun post(
        config: HermesAcpMcpServerConfig,
        request: JSONObject,
        authorization: String? = config.headers["Authorization"],
        origin: String? = null,
        protocolVersion: String? = ManaMcpCapabilityServer.PROTOCOL_VERSION
    ): HttpResult {
        val connection = URL(config.url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 2_000
        connection.readTimeout = 2_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json, text/event-stream")
        authorization?.let { connection.setRequestProperty("Authorization", it) }
        origin?.let { connection.setRequestProperty("Origin", it) }
        protocolVersion?.let { connection.setRequestProperty("MCP-Protocol-Version", it) }
        val payload = request.toString().toByteArray(StandardCharsets.UTF_8)
        connection.setFixedLengthStreamingMode(payload.size)
        connection.outputStream.use { it.write(payload) }
        val status = connection.responseCode
        val stream = if (status >= 400) connection.errorStream else connection.inputStream
        val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
        connection.disconnect()
        return HttpResult(status, body)
    }

    private fun postWithRawOrigin(
        config: HermesAcpMcpServerConfig,
        request: JSONObject,
        origin: String
    ): HttpResult {
        val uri = URI(config.url)
        val port = uri.port
        val payload = request.toString().toByteArray(StandardCharsets.UTF_8)
        val requestHead = buildString {
            append("POST /mcp HTTP/1.1\r\n")
            append("Host: 127.0.0.1:").append(port).append("\r\n")
            append("Authorization: ").append(config.headers.getValue("Authorization")).append("\r\n")
            append("Origin: ").append(origin).append("\r\n")
            append("Content-Type: application/json\r\n")
            append("Accept: application/json, text/event-stream\r\n")
            append("MCP-Protocol-Version: ").append(ManaMcpCapabilityServer.PROTOCOL_VERSION).append("\r\n")
            append("Content-Length: ").append(payload.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)

        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 2_000
            socket.getOutputStream().apply {
                write(requestHead)
                write(payload)
                flush()
            }
            val response = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val headerEnd = response.indexOf("\r\n\r\n")
            require(headerEnd >= 0) { "Server returned an invalid HTTP response" }
            val statusLine = response.substringBefore("\r\n")
            val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: error("Server returned an invalid HTTP status line")
            return HttpResult(status, response.substring(headerEnd + 4))
        }
    }

    @Test fun startsOnLoopbackAndPublishesAnAuthenticatedHttpMcpEndpoint() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val config = server.start()
            assertTrue(config.url.startsWith("http://127.0.0.1:"))
            assertTrue(config.url.endsWith("/mcp"))
            assertTrue(config.name.isNotBlank())
            assertTrue(config.headers["Authorization"]?.startsWith("Bearer ") == true)
            assertEquals(config, server.configuration())
        } finally {
            server.close()
        }
    }

    @Test fun servesInitializeToolsListAndToolCallOverStreamableHttp() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val config = server.start()
            val initialized = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "initialize")
                    .put("params", JSONObject().put("protocolVersion", ManaMcpCapabilityServer.PROTOCOL_VERSION)
                        .put("capabilities", JSONObject())
                        .put("clientInfo", JSONObject().put("name", "hermes-test").put("version", "1.0")))
            )
            assertEquals(200, initialized.status)
            assertEquals(
                ManaMcpCapabilityServer.PROTOCOL_VERSION,
                JSONObject(initialized.body).getJSONObject("result").getString("protocolVersion")
            )

            val listed = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list")
                    .put("params", JSONObject())
            )
            assertEquals(200, listed.status)
            val tools = JSONObject(listed.body).getJSONObject("result").getJSONArray("tools")
            assertEquals(2, tools.length())
            assertEquals("device.open_url", tools.getJSONObject(0).getString("name"))
            assertEquals("memory.recall", tools.getJSONObject(1).getString("name"))

            val called = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "tools/call")
                    .put("params", JSONObject().put("name", "memory.recall")
                        .put("arguments", JSONObject().put("input", "plans")))
            )
            assertEquals(200, called.status)
            assertEquals(
                "memory.recall:plans",
                JSONObject(called.body).getJSONObject("result").getJSONArray("content")
                    .getJSONObject(0).getString("text")
            )
        } finally {
            server.close()
        }
    }

    @Test fun supportsHermesSdkV2AutoDiscoveryFallbackToLegacyInitialize() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val config = server.start()
            // Hermes MCP SDK v2 first probes server/discover when mode=auto.
            // A legacy-compatible endpoint answers JSON-RPC method-not-found.
            val discovery = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 20).put("method", "server/discover")
                    .put("params", JSONObject()),
                protocolVersion = null
            )
            assertEquals(200, discovery.status)
            val discoveryError = JSONObject(discovery.body).getJSONObject("error")
            assertEquals(-32601, discoveryError.getInt("code"))

            // The SDK then falls back to the handshake used by pre-2026 MCP servers.
            val initialized = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 21).put("method", "initialize")
                    .put(
                        "params",
                        JSONObject()
                            .put("protocolVersion", "2025-11-25")
                            .put("capabilities", JSONObject())
                            .put("clientInfo", JSONObject().put("name", "hermes-agent").put("version", "2.3.0"))
                    ),
                protocolVersion = null
            )
            assertEquals(200, initialized.status)
            assertEquals(
                ManaMcpCapabilityServer.PROTOCOL_VERSION,
                JSONObject(initialized.body).getJSONObject("result").getString("protocolVersion")
            )

            val acknowledged = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized"),
                protocolVersion = ManaMcpCapabilityServer.PROTOCOL_VERSION
            )
            assertEquals(202, acknowledged.status)
            assertTrue(acknowledged.body.isEmpty())

            val listed = post(
                config,
                JSONObject().put("jsonrpc", "2.0").put("id", 22).put("method", "tools/list"),
                protocolVersion = ManaMcpCapabilityServer.PROTOCOL_VERSION
            )
            assertEquals(200, listed.status)
            assertEquals(
                2,
                JSONObject(listed.body).getJSONObject("result").getJSONArray("tools").length()
            )
        } finally {
            server.close()
        }
    }

    @Test fun notificationsReceiveAcceptedWithoutJsonRpcResponse() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val result = post(
                server.start(),
                JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized")
            )
            assertEquals(202, result.status)
            assertTrue(result.body.isEmpty())
        } finally {
            server.close()
        }
    }

    @Test fun rejectsUnauthorizedAndCrossOriginRequests() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val config = server.start()
            val request = JSONObject().put("jsonrpc", "2.0").put("id", 9).put("method", "ping")
            assertEquals(401, post(config, request, authorization = "Bearer wrong-token").status)
            assertEquals(
                403,
                postWithRawOrigin(config, request, "http://attacker.example").status
            )
        } finally {
            server.close()
        }
    }

    @Test fun rejectsProtocolVersionMismatch() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val result = post(
                server.start(),
                JSONObject().put("jsonrpc", "2.0").put("id", 10).put("method", "ping"),
                protocolVersion = "1999-01-01"
            )
            assertEquals(400, result.status)
            assertEquals(-32000, JSONObject(result.body).getJSONObject("error").getInt("code"))
        } finally {
            server.close()
        }
    }

    @Test fun explicitNullJsonRpcIdIsRejectedAndNotTreatedAsNotification() {
        val server = ManaMcpHttpServer(ManaMcpCapabilityServer(FakeHost()))
        try {
            val result = post(
                server.start(),
                JSONObject().put("jsonrpc", "2.0").put("id", JSONObject.NULL).put("method", "ping")
            )
            assertEquals(400, result.status)
            val error = JSONObject(result.body).getJSONObject("error")
            assertEquals(-32600, error.getInt("code"))
        } finally {
            server.close()
        }
    }
}
