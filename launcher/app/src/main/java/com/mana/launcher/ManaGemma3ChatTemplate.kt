package com.mana.launcher

/** Gemma 3 turn format for the pinned Gemma 3 1B instruction-tuned GGUF. */
internal object ManaGemma3ChatTemplate {
    private const val OWNER_REQUEST_MARKER = "\n\nЗапрос владельца:\n"

    fun format(prompt: String): String {
        require(prompt.isNotBlank()) { "Gemma 3 prompt must not be blank." }
        val marker = prompt.indexOf(OWNER_REQUEST_MARKER)
        val systemPrompt = if (marker >= 0) prompt.substring(0, marker) else ManaPersona.SYSTEM_PROMPT
        val userPrompt = if (marker >= 0) {
            prompt.substring(marker + OWNER_REQUEST_MARKER.length)
        } else prompt
        require(systemPrompt.isNotBlank() && userPrompt.isNotBlank()) {
            "Gemma 3 requires non-empty system and user messages."
        }
        return buildString {
            append("<bos><start_of_turn>system\n")
            append(systemPrompt.trim())
            append("<end_of_turn>\n")
            append("<start_of_turn>user\n")
            append(userPrompt.trim())
            append("<end_of_turn>\n")
            append("<start_of_turn>model\n")
        }
    }
}
