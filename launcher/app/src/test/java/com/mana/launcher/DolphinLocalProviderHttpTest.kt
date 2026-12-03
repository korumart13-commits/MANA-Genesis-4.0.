package com.mana.launcher

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class DolphinLocalProviderHttpTest {
    private fun withServer(response: (String) -> Pair<Int, String>, test: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/") { exchange ->
            val request = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val (status, body) = response(request)
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            test("http://127.0.0.1:${server.address.port}")
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test fun healthProbeRequiresSuccessfulHttpResponse() {
        withServer({ 200 to """{"status":"ok"}""" }) { base ->
            assertTrue(DolphinLocalProvider(base).isAvailable())
        }
        withServer({ 503 to """{"status":"unavailable"}""" }) { base ->
            assertFalse(DolphinLocalProvider(base).isAvailable())
        }
    }

    @Test fun generateUsesChatCompletionsAndReturnsAssistantText() = runBlocking {
        withServer({ request ->
            assertTrue(request.contains("\"model\":\"dolphin-2.9\""))
            assertTrue(request.contains("\"role\":\"user\""))
            200 to """{"choices":[{"message":{"content":"Привет, я MANA."}}]}"""
        }) { base ->
            assertEquals("Привет, я MANA.", DolphinLocalProvider(base).generate("Привет"))
        }
    }

    @Test fun generateRejectsHttpErrorsAndEmptyResponses() = runBlocking {
        withServer({ 500 to """{"error":"offline"}""" }) { base ->
            try {
                DolphinLocalProvider(base).generate("hello")
                throw AssertionError("Expected HTTP failure")
            } catch (expected: IllegalStateException) {
                assertTrue(expected.message.orEmpty().contains("HTTP 500"))
            }
        }
        withServer({ 200 to """{"choices":[{"message":{"content":" "}}]}""" }) { base ->
            try {
                DolphinLocalProvider(base).generate("hello")
                throw AssertionError("Expected empty response failure")
            } catch (expected: IllegalArgumentException) {
                assertTrue(expected.message.orEmpty().contains("empty response"))
            }
        }
    }
}
