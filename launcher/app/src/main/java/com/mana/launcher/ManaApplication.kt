package com.mana.launcher

import android.app.Application
import com.mana.voice.ManaVoiceEngineHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bridges the bundled MANA Voice IME to the already-owned in-process Engine.
 * Selected keyboard text is always processed locally and without personal-memory export.
 */
class ManaApplication : Application(), ManaVoiceEngineHost {
    private val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun requestTextAssist(prompt: String, callback: (Result<String>) -> Unit) {
        val runtime = ManaEngineProcessOwner.engineRuntime()
        if (runtime == null || !ManaEngineProcessOwner.isRunning()) {
            callback(Result.failure(IllegalStateException("Сначала открой MANA XZ и дождись запуска MANA Engine.")))
            return
        }
        voiceScope.launch {
            val result = runCatching {
                runtime.think(
                    text = prompt,
                    allowCloud = false,
                    sensitive = true,
                    preferredCloudProvider = null,
                    includePersonalMemory = false,
                    memoryQuery = prompt,
                    allowPersonalMemoryToCloud = false
                ).text
            }
            withContext(Dispatchers.Main) { callback(result) }
        }
    }

    override fun onTerminate() {
        voiceScope.cancel()
        super.onTerminate()
    }
}
