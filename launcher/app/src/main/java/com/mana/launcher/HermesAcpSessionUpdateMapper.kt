package com.mana.launcher

import org.json.JSONObject

/**
 * Converts ACP session/update notifications into typed, UI-safe activity.
 *
 * ACP tool events describe Hermes' own tool execution; they are activity records,
 * not MANA tool proposals and must never be routed to the MANA tool executor.
 */
internal sealed interface HermesAcpSessionUpdate {
    data class MessageChunk(val text: String) : HermesAcpSessionUpdate
    data class ThoughtChunk(val text: String) : HermesAcpSessionUpdate
    data class ToolCallStarted(
        val toolCallId: String,
        val title: String,
        val kind: String,
        val status: String
    ) : HermesAcpSessionUpdate
    data class ToolCallProgress(
        val toolCallId: String,
        val status: String
    ) : HermesAcpSessionUpdate
    data class ModeChanged(val modeId: String) : HermesAcpSessionUpdate
    data class Usage(
        val used: Int?,
        val size: Int?
    ) : HermesAcpSessionUpdate
    data class Unknown(val type: String) : HermesAcpSessionUpdate
}

internal object HermesAcpSessionUpdateMapper {
    private const val MAX_TEXT_CHARS = 32 * 1024

    fun parse(params: JSONObject): HermesAcpSessionUpdate? {
        val update = params.optJSONObject("update") ?: return null
        val type = update.optString("sessionUpdate").take(96)
        if (type.isBlank()) return null

        return when (type) {
            "agent_message_chunk" -> textChunk(update)?.let { HermesAcpSessionUpdate.MessageChunk(it) }
            "agent_thought_chunk" -> textChunk(update)?.let { HermesAcpSessionUpdate.ThoughtChunk(it) }
            "tool_call" -> {
                val id = update.optString("toolCallId").take(256)
                if (id.isBlank()) null else HermesAcpSessionUpdate.ToolCallStarted(
                    toolCallId = id,
                    title = update.optString("title").take(512),
                    kind = update.optString("kind").take(96),
                    status = update.optString("status").take(64)
                )
            }
            "tool_call_update" -> {
                val id = update.optString("toolCallId").take(256)
                if (id.isBlank()) null else HermesAcpSessionUpdate.ToolCallProgress(
                    toolCallId = id,
                    status = update.optString("status").take(64)
                )
            }
            "current_mode_update" -> {
                val mode = update.optString("currentModeId").take(128)
                if (mode.isBlank()) null else HermesAcpSessionUpdate.ModeChanged(mode)
            }
            "usage_update" -> {
                val usage = update.optJSONObject("usage") ?: JSONObject()
                HermesAcpSessionUpdate.Usage(
                    used = usage.optIntOrNull("used"),
                    size = usage.optIntOrNull("size")
                )
            }
            else -> HermesAcpSessionUpdate.Unknown(type)
        }
    }

    private fun textChunk(update: JSONObject): String? {
        val content = update.optJSONObject("content") ?: return null
        if (content.optString("type") != "text") return null
        return content.optString("text").take(MAX_TEXT_CHARS).takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.optIntOrNull(name: String): Int? {
        if (!has(name) || isNull(name)) return null
        val value = opt(name) as? Number ?: return null
        return value.toInt().takeIf { it >= 0 }
    }
}
