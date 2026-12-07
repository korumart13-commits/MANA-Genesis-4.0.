package com.mana.launcher

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Socket
import java.nio.charset.StandardCharsets

class HermesTermuxAcpBridgeTest {
    @Test
    fun authenticatedLoopbackHandshakeCarriesAcpJsonRpc() = runBlocking {
        val bridge = HermesTermuxAcpBridgeServer()
        val endpoint = bridge.start()
        val clientSocket = Socket("127.0.0.1", endpoint.port)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var transport: HermesAcpStdioTransport? = null
        try {
            clientSocket.getOutputStream().write(
                "MANA-HERMES-ACP/1 ${endpoint.token} READY\n".toByteArray(StandardCharsets.US_ASCII)
            )
            clientSocket.getOutputStream().flush()
            val activeTransport = bridge.awaitTransport()
            transport = activeTransport
            activeTransport.start(scope)

            val pending = async { activeTransport.request("initialize", JSONObject().put("protocolVersion", 1)) }
            val requestLine = withContext(Dispatchers.IO) {
                BufferedReader(InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8)).readLine()
            }
            val request = JSONObject(requestLine)
            assertEquals("2.0", request.getString("jsonrpc"))
            assertEquals("initialize", request.getString("method"))
            clientSocket.getOutputStream().write(
                JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", request.getLong("id"))
                    .put("result", JSONObject().put("protocolVersion", 1))
                    .toString()
                    .plus("\n")
                    .toByteArray(StandardCharsets.UTF_8)
            )
            clientSocket.getOutputStream().flush()
            assertEquals(1, pending.await().getInt("protocolVersion"))
        } finally {
            transport?.close()
            bridge.close()
            clientSocket.close()
            scope.cancel()
        }
    }

    @Test
    fun closingBridgeClosesTheAuthenticatedTransportSocket() = runBlocking {
        val bridge = HermesTermuxAcpBridgeServer()
        val endpoint = bridge.start()
        val clientSocket = Socket("127.0.0.1", endpoint.port)
        try {
            clientSocket.getOutputStream().write(
                "MANA-HERMES-ACP/1 ${endpoint.token} READY\\n".toByteArray(StandardCharsets.US_ASCII)
            )
            clientSocket.getOutputStream().flush()
            bridge.awaitTransport()
            bridge.close()
            val eof = withContext(Dispatchers.IO) { clientSocket.getInputStream().read() }
            assertEquals(-1, eof)
        } finally {
            bridge.close()
            clientSocket.close()
        }
    }

    @Test
    fun invalidBridgeTokenIsRejected() = runBlocking {
        val bridge = HermesTermuxAcpBridgeServer()
        val endpoint = bridge.start()
        val attempt = async { runCatching { bridge.awaitTransport(5_000) } }
        Socket("127.0.0.1", endpoint.port).use { socket ->
            socket.getOutputStream().write(
                "MANA-HERMES-ACP/1 invalid-token READY\n".toByteArray(StandardCharsets.US_ASCII)
            )
            socket.getOutputStream().flush()
        }
        val result = attempt.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("authentication"))
        bridge.close()
    }

    @Test
    fun missingHermesRuntimeIsReportedExplicitly() = runBlocking {
        val bridge = HermesTermuxAcpBridgeServer()
        val endpoint = bridge.start()
        val attempt = async { runCatching { bridge.awaitTransport(5_000) } }
        Socket("127.0.0.1", endpoint.port).use { socket ->
            socket.getOutputStream().write(
                "MANA-HERMES-ACP/1 ${endpoint.token} MISSING\n".toByteArray(StandardCharsets.US_ASCII)
            )
            socket.getOutputStream().flush()
        }
        val result = attempt.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("не найден"))
        bridge.close()
    }
}
