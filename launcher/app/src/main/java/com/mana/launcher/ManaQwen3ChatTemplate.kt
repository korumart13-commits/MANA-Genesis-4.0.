package com.mana.launcher

/**
 * Qwen3 chat template used only for the pinned recommended Qwen3 GGUF.
 * Other owner-imported models keep their caller-provided prompt unchanged.
 */
internal object ManaQwen3ChatTemplate {
    private const val OWNER_REQUEST_MARKER = "\n\nЗапрос владельца:\n"

    fun format(prompt: String): String {
        require(prompt.isNotBlank()) { "Qwen3 prompt must not be blank." }
        val marker = prompt.indexOf(OWNER_REQUEST_MARKER)
        val systemPrompt = if (marker >= 0) {
            prompt.substring(0, marker)
        } else {
            ManaPersona.SYSTEM_PROMPT
        }
        val userPrompt = if (marker >= 0) {
            prompt.substring(marker + OWNER_REQUEST_MARKER.length)
        } else {
            prompt
        }
        require(systemPrompt.isNotBlank() && userPrompt.isNotBlank()) {
            "Qwen3 requires non-empty system and user messages."
        }
        return buildString {
            append("<|im_start|>system\n")
            append(systemPrompt.trim())
            append("<|im_end|>\n")
            append("<|im_start|>user\n")
            append(userPrompt.trim())
            append("\n/no_think<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }
    }
}
