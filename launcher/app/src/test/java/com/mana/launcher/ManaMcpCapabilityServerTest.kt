package com.mana.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManaMcpCapabilityServerTest {
    private class FakeHost(
        private val tools: List<String>
    ) : ManaMcpToolHost {
        var lastToolId: String? = null
        var lastInput: String? = null
        var result = ManaMcpToolExecution(true, "completed")

        override fun registeredToolIds(): List<String> = tools

        override fun invokeTool(toolId: String, input: String): ManaMcpToolExecution {
            lastToolId = toolId
            lastInput = input
            return result
        }
    }

    @Test fun initializeAdvertisesMcpToolsCapability() {
        val server = ManaMcpCapabilityServer(FakeHost(emptyList()))
        val result = server.handle("initialize")
        assertEquals(ManaMcpCapabilityServer.PROTOCOL_VERSION, result.getString("protocolVersion"))
        assertTrue(result.getJSONObject("capabilities").has("tools"))
    }

    @Test fun toolsListPublishesEveryRegisteredCapabilityWithoutFiltering() {
        val host = FakeHost(listOf("device.open_url", "memory.search", "device.dial"))
        val result = ManaMcpCapabilityServer(host).handle("tools/list")
        val tools = result.getJSONArray("tools")
        assertEquals(3, tools.length())
        assertEquals("device.dial", tools.getJSONObject(0).getString("name"))
        assertEquals("device.open_url", tools.getJSONObject(1).getString("name"))
        assertEquals("memory.search", tools.getJSONObject(2).getString("name"))
        assertTrue(tools.getJSONObject(2).getJSONObject("inputSchema").has("properties"))
    }

    @Test fun toolsCallUsesCanonicalMANAHostAndReturnsResult() {
        val host = FakeHost(listOf("device.open_url"))
        val result = ManaMcpCapabilityServer(host).handle(
            "tools/call",
            JSONObject().put("name", "device.open_url")
                .put("arguments", JSONObject().put("input", "https://example.com"))
        )
        assertEquals("device.open_url", host.lastToolId)
        assertEquals("https://example.com", host.lastInput)
        assertFalse(result.getBoolean("isError"))
        assertEquals("completed", result.getJSONArray("content").getJSONObject(0).getString("text"))
    }

    @Test fun toolExecutionFailureIsReturnedAsMcpToolError() {
        val host = FakeHost(listOf("device.set_brightness"))
        host.result = ManaMcpToolExecution(false, "Android special access required")
        val result = ManaMcpCapabilityServer(host).handle(
            "tools/call",
            JSONObject().put("name", "device.set_brightness")
                .put("arguments", JSONObject().put("input", "180"))
        )
        assertTrue(result.getBoolean("isError"))
        assertEquals(
            "Android special access required",
            result.getJSONArray("content").getJSONObject(0).getString("text")
        )
    }

    @Test fun unknownMethodsAndUnregisteredToolsAreNotDispatched() {
        val server = ManaMcpCapabilityServer(FakeHost(listOf("device.open_url")))
        try {
            server.handle("resources/list")
            throw AssertionError("Expected method-not-found")
        } catch (error: ManaMcpProtocolException) {
            assertEquals(-32601, error.code)
        }
        try {
            server.handle(
                "tools/call",
                JSONObject().put("name", "terminal.exec")
                    .put("arguments", JSONObject().put("input", "whoami"))
            )
            throw AssertionError("Expected invalid-params")
        } catch (error: ManaMcpProtocolException) {
            assertEquals(-32602, error.code)
        }
    }
}
