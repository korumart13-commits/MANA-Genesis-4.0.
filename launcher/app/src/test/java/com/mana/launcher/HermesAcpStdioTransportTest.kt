package com.mana.launcher

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

class HermesAcpStdioTransportTest {
    @Test fun requestUsesJsonRpcAndCorrelatesResponse() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(clientStdin, clientStdout)
        try {
            transport.start(scope)
            val pending = async { transport.request("initialize", JSONObject().put("protocolVersion", 1)) }
            val line = with(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            }) { this }
            val sent = JSONObject(line)
            assertEquals("2.0", sent.getString("jsonrpc"))
            assertEquals("initialize", sent.getString("method"))
            val response = JSONObject().put("jsonrpc", "2.0").put("id", sent.getLong("id"))
                .put("result", JSONObject().put("protocolVersion", 1))
            agentStdout.write((response.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()
            assertEquals(1, pending.await().getInt("protocolVersion"))
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun rejectsResponseWithoutJsonRpcVersionAndFailsPendingRequest() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val failure = CompletableDeferred<Exception>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(
            clientStdin,
            clientStdout,
            onFailure = { failure.complete(it) }
        )
        try {
            transport.start(scope)
            val pending = async { runCatching { transport.request("initialize", JSONObject()) } }
            val sent = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            })
            val malformed = JSONObject()
                .put("id", sent.getLong("id"))
                .put("result", JSONObject().put("ready", true))
            agentStdout.write((malformed.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()

            assertTrue(failure.await().message?.contains("JSON-RPC 2.0") == true)
            assertTrue(pending.await().isFailure)
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun rejectsStringIdForClientResponseInsteadOfCoercingItToLong() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val failure = CompletableDeferred<Exception>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(
            clientStdin,
            clientStdout,
            onFailure = { failure.complete(it) }
        )
        try {
            transport.start(scope)
            val pending = async { runCatching { transport.request("initialize", JSONObject()) } }
            val sent = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            })
            val malformed = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", sent.getLong("id").toString())
                .put("result", JSONObject().put("ready", true))
            agentStdout.write((malformed.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()

            assertTrue(failure.await().message?.contains("response ID") == true)
            assertTrue(pending.await().isFailure)
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun serverPermissionRequestsWithoutHostHandlerAreCancelled() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(clientStdin, clientStdout)
        try {
            transport.start(scope)
            val request = JSONObject().put("jsonrpc", "2.0").put("id", 44)
                .put("method", "session/request_permission").put("params", JSONObject())
            agentStdout.write((request.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()
            val response = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            })
            assertEquals(44, response.getInt("id"))
            assertEquals("cancelled", response.getJSONObject("result").getJSONObject("outcome").getString("outcome"))
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun pendingPermissionDoesNotBlockOtherResponses() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val permissionEntered = CompletableDeferred<Unit>()
        val releasePermission = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(
            clientStdin,
            clientStdout,
            onServerRequest = { _, _ ->
                permissionEntered.complete(Unit)
                releasePermission.await()
                JSONObject().put("outcome", JSONObject().put("outcome", "cancelled"))
            }
        )
        val reader = BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8))
        try {
            transport.start(scope)
            val permissionRequest = JSONObject().put("jsonrpc", "2.0").put("id", 44)
                .put("method", "session/request_permission").put("params", JSONObject())
            agentStdout.write((permissionRequest.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()
            permissionEntered.await()

            val pending = async { transport.request("initialize", JSONObject()) }
            val outgoing = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) { reader.readLine() })
            agentStdout.write(
                (JSONObject().put("jsonrpc", "2.0").put("id", outgoing.getLong("id"))
                    .put("result", JSONObject().put("ready", true)).toString() + "\n")
                    .toByteArray(StandardCharsets.UTF_8)
            )
            agentStdout.flush()
            assertTrue(pending.await().getBoolean("ready"))

            releasePermission.complete(Unit)
            val permissionResponse = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) { reader.readLine() })
            assertEquals(44, permissionResponse.getInt("id"))
            assertEquals("cancelled", permissionResponse.getJSONObject("result")
                .getJSONObject("outcome").getString("outcome"))
        } finally {
            releasePermission.complete(Unit)
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun promptCapturesOnlyAssistantChunksFromTheActiveSession() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(clientStdin, clientStdout)
        val client = HermesAcpClient(transport)
        try {
            transport.start(scope)
            val pending = async { client.promptWithCapturedText("session-1", "original question") }
            val sent = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            })
            assertEquals("session/prompt", sent.getString("method"))

            fun notification(sessionId: String, kind: String, text: String) = JSONObject()
                .put("jsonrpc", "2.0")
                .put("method", "session/update")
                .put(
                    "params",
                    JSONObject()
                        .put("sessionId", sessionId)
                        .put(
                            "update",
                            JSONObject()
                                .put("sessionUpdate", kind)
                                .put("content", JSONObject().put("type", "text").put("text", text))
                        )
                )

            val frames = listOf(
                notification("another-session", "agent_message_chunk", "ignore me"),
                notification("session-1", "agent_thought_chunk", "do not capture reasoning"),
                notification("session-1", "agent_message_chunk", "Final "),
                notification("session-1", "agent_message_chunk", "answer")
            ).joinToString(separator = "") { it.toString() + "\\n" } +
                JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", sent.getLong("id"))
                    .put("result", JSONObject().put("stopReason", "end_turn"))
                    .toString() + "\\n"
            agentStdout.write(frames.toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()

            val result = pending.await()
            assertEquals("Final answer", result.assistantText)
            assertEquals("end_turn", result.response.getString("stopReason"))
            assertTrue(!result.textTruncated)
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun acpClientWiresSessionUpdatesAndHostPermissionDecisions() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val receivedUpdate = CompletableDeferred<HermesAcpSessionUpdate>()
        val permissionHandler = HermesAcpPermissionHandler(
            HermesAcpPermissionDecider { request ->
                assertEquals("tool-9", request.toolCallId)
                HermesAcpPermissionDecision("allow_always")
            }
        )
        val transport = HermesAcpStdioTransport(clientStdin, clientStdout)
        val client = HermesAcpClient(transport, { receivedUpdate.complete(it) }, permissionHandler)
        val reader = BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8))
        try {
            transport.start(scope)
            val update = JSONObject().put("jsonrpc", "2.0").put("method", "session/update")
                .put("params", JSONObject().put("sessionId", "session-1").put("update",
                    JSONObject().put("sessionUpdate", "agent_message_chunk")
                        .put("content", JSONObject().put("type", "text").put("text", "Hello from Hermes"))))
            agentStdout.write((update.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()
            assertEquals(HermesAcpSessionUpdate.MessageChunk("Hello from Hermes"), receivedUpdate.await())

            val permission = JSONObject().put("jsonrpc", "2.0").put("id", 91)
                .put("method", "session/request_permission")
                .put("params", JSONObject().put("sessionId", "session-1")
                    .put("toolCall", JSONObject().put("toolCallId", "tool-9").put("title", "Use terminal"))
                    .put("options", org.json.JSONArray()
                        .put(JSONObject().put("optionId", "allow_once").put("kind", "allow_once").put("name", "Allow once"))
                        .put(JSONObject().put("optionId", "allow_always").put("kind", "allow_always").put("name", "Always allow"))))
            agentStdout.write((permission.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            agentStdout.flush()
            val response = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) { reader.readLine() })
            assertEquals(91, response.getInt("id"))
            assertEquals("selected", response.getJSONObject("result").getJSONObject("outcome").getString("outcome"))
            assertEquals("allow_always", response.getJSONObject("result").getJSONObject("outcome").getString("optionId"))
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

    @Test fun oversizedFrameIsRejected() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val failure = CompletableDeferred<Exception>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(
            clientStdin,
            clientStdout,
            onFailure = { failure.complete(it) },
            maxFrameBytes = 1_024
        )
        try {
            transport.start(scope)
            agentStdout.write(ByteArray(1_025) { 'x'.code.toByte() } + byteArrayOf(10))
            agentStdout.flush()
            assertTrue(failure.await().message?.contains("size limit") == true)
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
        }
    }
    @Test fun acpNewSessionRegistersTheProvidedMcpHttpServer() = runBlocking {
        val agentStdout = PipedOutputStream()
        val clientStdin = PipedInputStream(agentStdout)
        val clientStdout = PipedOutputStream()
        val agentStdin = PipedInputStream(clientStdout)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = HermesAcpStdioTransport(clientStdin, clientStdout)
        val client = HermesAcpClient(transport)
        try {
            transport.start(scope)
            val config = HermesAcpMcpServerConfig(
                name = "mana-capabilities",
                url = "http://127.0.0.1:41234/mcp",
                headers = mapOf("Authorization" to "Bearer ephemeral-token")
            )
            val pending = async { client.newSession("/data/user/0/com.mana.launcher/files", listOf(config)) }
            val request = JSONObject(kotlinx.coroutines.withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(agentStdin, StandardCharsets.UTF_8)).readLine()
            })
            assertEquals("session/new", request.getString("method"))
            val server = request.getJSONObject("params").getJSONArray("mcpServers").getJSONObject(0)
            assertEquals("mana-capabilities", server.getString("name"))
            assertEquals("http://127.0.0.1:41234/mcp", server.getString("url"))
            assertEquals(
                "Bearer ephemeral-token",
                server.getJSONArray("headers").getJSONObject(0).getString("value")
            )
            agentStdout.write(
                (JSONObject().put("jsonrpc", "2.0").put("id", request.getLong("id"))
                    .put("result", JSONObject().put("sessionId", "hermes-session-1"))
                    .toString() + "\n").toByteArray(StandardCharsets.UTF_8)
            )
            agentStdout.flush()
            assertEquals("hermes-session-1", pending.await())
        } finally {
            transport.close()
            scope.cancel()
            agentStdout.close()
            clientStdout.close()
            agentStdin.close()
        }
    }

}
