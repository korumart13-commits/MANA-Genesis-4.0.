package com.mana.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HermesAcpSessionUpdateMapperTest {
    @Test fun mapsAssistantTextChunks() {
        val result = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("content", JSONObject().put("type", "text").put("text", "Hello")))
        )
        assertEquals(HermesAcpSessionUpdate.MessageChunk("Hello"), result)
    }

    @Test fun mapsToolActivityWithoutCreatingMANAExecutionProposal() {
        val result = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject()
                .put("sessionUpdate", "tool_call")
                .put("toolCallId", "call-1")
                .put("title", "Search the web")
                .put("kind", "search")
                .put("status", "in_progress"))
        )
        assertEquals(
            HermesAcpSessionUpdate.ToolCallStarted("call-1", "Search the web", "search", "in_progress"),
            result
        )
    }

    @Test fun mapsToolProgressAndUsage() {
        val progress = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject()
                .put("sessionUpdate", "tool_call_update")
                .put("toolCallId", "call-1").put("status", "completed"))
        )
        assertEquals(HermesAcpSessionUpdate.ToolCallProgress("call-1", "completed"), progress)

        val usage = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject()
                .put("sessionUpdate", "usage_update")
                .put("usage", JSONObject().put("used", 128).put("size", 4096)))
        )
        assertEquals(HermesAcpSessionUpdate.Usage(128, 4096), usage)
    }

    @Test fun ignoresMalformedTextAndMissingUpdates() {
        val malformed = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject()
                .put("sessionUpdate", "agent_message_chunk")
                .put("content", JSONObject().put("type", "image")))
        )
        assertNull(malformed)
        assertNull(HermesAcpSessionUpdateMapper.parse(JSONObject()))
    }

    @Test fun preservesUnknownUpdateTypesForForwardCompatibility() {
        val result = HermesAcpSessionUpdateMapper.parse(
            JSONObject().put("update", JSONObject().put("sessionUpdate", "future_update"))
        )
        assertEquals(HermesAcpSessionUpdate.Unknown("future_update"), result)
    }
}
