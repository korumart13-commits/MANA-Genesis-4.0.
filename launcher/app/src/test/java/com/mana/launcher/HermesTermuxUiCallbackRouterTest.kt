package com.mana.launcher

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesTermuxUiCallbackRouterTest {
    private fun permissionParams() = JSONObject()
        .put("sessionId", "session-1")
        .put("toolCall", JSONObject().put("toolCallId", "call-1"))
        .put("options", JSONArray().put(
            JSONObject().put("optionId", "allow_once").put("kind", "allow_once").put("name", "Allow once")
        ))

    @Test
    fun clearDetachesActivityCallbacksAndFailsClosedForPendingPermissionRequests() = runBlocking {
        val router = HermesTermuxUiCallbackRouter()
        val firstUpdates = mutableListOf<String>()
        val firstFailures = mutableListOf<String>()
        val handler = HermesAcpPermissionHandler(
            HermesAcpPermissionDecider { HermesAcpPermissionDecision("allow_once") }
        )
        router.bind(
            permissionHandler = handler,
            onSessionUpdate = { firstUpdates += (it as HermesAcpSessionUpdate.ModeChanged).modeId },
            onTransportFailure = { firstFailures += it.message.orEmpty() }
        )

        val allowed = router.handlePermissionRequest("session/request_permission", permissionParams())
        assertEquals(
            "allow_once",
            allowed.getJSONObject("outcome").getString("optionId")
        )
        router.onSessionUpdate(HermesAcpSessionUpdate.ModeChanged("first"))
        router.onTransportFailure(IllegalStateException("first failure"))

        router.clear()
        router.onSessionUpdate(HermesAcpSessionUpdate.ModeChanged("detached"))
        router.onTransportFailure(IllegalStateException("detached failure"))
        val cancelled = router.handlePermissionRequest("session/request_permission", permissionParams())

        assertEquals(listOf("first"), firstUpdates)
        assertEquals(listOf("first failure"), firstFailures)
        assertEquals("cancelled", cancelled.getJSONObject("outcome").getString("outcome"))
    }

    @Test
    fun rebindRoutesEventsOnlyToTheCurrentActivity() = runBlocking {
        val router = HermesTermuxUiCallbackRouter()
        val first = mutableListOf<String>()
        val second = mutableListOf<String>()
        router.bind(
            permissionHandler = null,
            onSessionUpdate = { first += (it as HermesAcpSessionUpdate.ModeChanged).modeId },
            onTransportFailure = {}
        )
        router.onSessionUpdate(HermesAcpSessionUpdate.ModeChanged("old"))
        router.clear()
        router.bind(
            permissionHandler = null,
            onSessionUpdate = { second += (it as HermesAcpSessionUpdate.ModeChanged).modeId },
            onTransportFailure = {}
        )
        router.onSessionUpdate(HermesAcpSessionUpdate.ModeChanged("new"))

        assertEquals(listOf("old"), first)
        assertEquals(listOf("new"), second)
    }

    @Test
    fun staleActivityTokenCannotClearCallbacksBoundByANewerActivity() = runBlocking {
        val router = HermesTermuxUiCallbackRouter()
        val oldActivityUpdates = mutableListOf<String>()
        val newActivityUpdates = mutableListOf<String>()
        val oldToken = router.bind(
            permissionHandler = null,
            onSessionUpdate = { oldActivityUpdates += (it as HermesAcpSessionUpdate.ModeChanged).modeId },
            onTransportFailure = {}
        )
        router.bind(
            permissionHandler = null,
            onSessionUpdate = { newActivityUpdates += (it as HermesAcpSessionUpdate.ModeChanged).modeId },
            onTransportFailure = {}
        )

        router.clear(oldToken)
        router.onSessionUpdate(HermesAcpSessionUpdate.ModeChanged("current"))

        assertTrue(oldActivityUpdates.isEmpty())
        assertEquals(listOf("current"), newActivityUpdates)
    }
}
