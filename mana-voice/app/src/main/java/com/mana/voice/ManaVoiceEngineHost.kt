package com.mana.voice

/** Implemented only by the unified MANA launcher package. */
interface ManaVoiceEngineHost {
    /** Runs an explicit user-selected text request locally; implementations must not export it to cloud. */
    fun requestTextAssist(prompt: String, callback: (Result<String>) -> Unit)
}
