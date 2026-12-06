package com.mana.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class ManaMcpHttpServerTest {
    private class FakeHost : ManaMcpToolHost {
        override fun registeredToolIds(): List<String> = listOf("device.open_url", "memory.recall")
        override fun invokeTool(toolId: String, input: String): ManaMcpToolExecution =
            ManaMcpToolExecution(true, "$toolId:$input")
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
                post(config, request, origin = "http://attacker.example").status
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
