package com.mana.launcher

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class HermesAcpPermissionHandlerTest {
    @Test fun forwardsAllOfferedChoicesAndReturnsSelectedOutcome() = runBlocking {
        var received: HermesAcpPermissionRequest? = null
        val handler = HermesAcpPermissionHandler(HermesAcpPermissionDecider { request ->
            received = request
            HermesAcpPermissionDecision("allow_always")
        })
        val params = JSONObject()
            .put("sessionId", "session-1")
            .put("toolCall", JSONObject()
                .put("toolCallId", "tool-1")
                .put("title", "Run a command")
                .put("rawInput", JSONObject().put("command", "git status")))
            .put("options", JSONArray()
                .put(JSONObject().put("optionId", "allow_once").put("kind", "allow_once").put("name", "Allow once"))
                .put(JSONObject().put("optionId", "allow_always").put("kind", "allow_always").put("name", "Always allow"))
                .put(JSONObject().put("optionId", "deny").put("kind", "reject_once").put("name", "Deny")))

        val result = handler.handle("session/request_permission", params)
        assertEquals("session-1", received?.sessionId)
        assertEquals(3, received?.options?.size)
        assertEquals("git status", received?.rawInput?.getString("command"))
        assertEquals("selected", result.getJSONObject("outcome").getString("outcome"))
        assertEquals("allow_always", result.getJSONObject("outcome").getString("optionId"))
    }

    @Test fun dismissedPermissionPromptReturnsCancelledOutcome() = runBlocking {
        val handler = HermesAcpPermissionHandler(
            HermesAcpPermissionDecider { HermesAcpPermissionDecision(null) }
        )
        val params = JSONObject()
            .put("sessionId", "session-1")
            .put("toolCall", JSONObject().put("toolCallId", "tool-1"))
            .put("options", JSONArray().put(
                JSONObject().put("optionId", "allow").put("kind", "allow_once").put("name", "Allow")
            ))
        val result = handler.handle("session/request_permission", params)
        assertEquals("cancelled", result.getJSONObject("outcome").getString("outcome"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesDecisionNotOfferedByHermes() = runBlocking {
        val handler = HermesAcpPermissionHandler(
            HermesAcpPermissionDecider { HermesAcpPermissionDecision("invented_option") }
        )
        val params = JSONObject()
            .put("sessionId", "session-1")
            .put("toolCall", JSONObject().put("toolCallId", "tool-1"))
            .put("options", JSONArray().put(
                JSONObject().put("optionId", "deny").put("kind", "reject_once").put("name", "Deny")
            ))
        handler.handle("session/request_permission", params)
        Unit
    }
}
