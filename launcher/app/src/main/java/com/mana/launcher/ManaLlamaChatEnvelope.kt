package com.mana.launcher

import java.util.Base64

/**
 * Versioned, ASCII-only message envelope for the JNI boundary.
 *
 * Content is UTF-8 encoded and then Base64 encoded so newlines, Cyrillic text
 * and supplementary Unicode characters cannot corrupt framing.
 * The native runtime turns these entries into llama_chat_message records and
 * lets the GGUF's embedded chat template format the actual prompt.
 */
internal data class ManaLlamaChatMessage(
    val role: String,
    val content: String
)

internal object ManaLlamaChatEnvelope {
    private const val HEADER = "MANA_CHAT_V1"
    private const val MAX_MESSAGES = 10
    private const val MAX_CONTENT_CHARS = 32_000
    private const val MAX_ENVELOPE_CHARS = 128 * 1024
    private val allowedRoles = setOf("system", "user", "assistant")

    fun encode(messages: List<ManaLlamaChatMessage>): String {
        require(messages.size in 1..MAX_MESSAGES) {
            "MANA chat envelope must contain between 1 and $MAX_MESSAGES messages."
        }
        require(messages.first().role == "system") {
            "The first MANA chat message must be the system instruction."
        }
        require(messages.drop(1).none { it.role == "system" }) {
            "Only one leading system message is allowed."
        }

        val envelope = buildString {
            append(HEADER).append('\n')
            append(messages.size).append('\n')
            messages.forEach { message ->
                require(message.role in allowedRoles) { "Unsupported MANA chat role: ${message.role}" }
                require(message.content.isNotBlank() && message.content.length <= MAX_CONTENT_CHARS) {
                    "MANA chat message is empty or too large."
                }
                val encoded = Base64.getEncoder().encodeToString(message.content.toByteArray(Charsets.UTF_8))
                append(message.role).append('\n')
                append(encoded).append('\n')
            }
        }
        require(envelope.length <= MAX_ENVELOPE_CHARS) {
            "MANA chat envelope exceeds the native payload limit."
        }
        return envelope
    }
}
