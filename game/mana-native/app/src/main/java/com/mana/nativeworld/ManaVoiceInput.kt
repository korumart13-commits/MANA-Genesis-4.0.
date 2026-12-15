package com.mana.nativeworld

import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File

/**
 * Local streaming Russian speech input. The owner Activity controls its lifetime:
 * stop it on pause/destroy and pause it while MANA's TTS is speaking.
 */
class ManaVoiceInput(
    private val modelDirectory: File,
    private val onPartial: (String) -> Unit,
    private val onText: (String) -> Unit,
    private val onError: (String) -> Unit
) : AutoCloseable {
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null
    private var lastDelivered = ""
    private var lastDeliveredAt = 0L

    @Synchronized
    fun start() {
        if (service != null) return
        val loadedModel = Model(modelDirectory.absolutePath)
        try {
            val loadedRecognizer = Recognizer(loadedModel, 16000.0f)
            val loadedService = SpeechService(loadedRecognizer, 16000.0f)
            model = loadedModel
            recognizer = loadedRecognizer
            service = loadedService
            val started = loadedService.startListening(object : RecognitionListener {
                override fun onPartialResult(hypothesis: String) {
                    parse(hypothesis, "partial")?.let(onPartial)
                }

                override fun onResult(hypothesis: String) {
                    deliver(parse(hypothesis, "text"))
                }

                override fun onFinalResult(hypothesis: String) {
                    deliver(parse(hypothesis, "text"))
                }

                override fun onError(exception: Exception) {
                    onError(exception.message ?: "Ошибка локального распознавания")
                }

                override fun onTimeout() = Unit
            })
            check(started) { "Не удалось запустить микрофон" }
        } catch (error: Throwable) {
            stop()
            runCatching { loadedModel.close() }
            throw error
        }
    }

    private fun parse(json: String, key: String): String? =
        runCatching { JSONObject(json).optString(key).trim().takeIf { it.isNotBlank() } }.getOrNull()

    @Synchronized
    private fun deliver(text: String?) {
        if (text.isNullOrBlank()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (text == lastDelivered && now - lastDeliveredAt < 1800L) return
        lastDelivered = text
        lastDeliveredAt = now
        onText(text)
    }

    fun pause() {
        service?.setPause(true)
    }

    fun resume() {
        service?.setPause(false)
    }

    @Synchronized
    fun stop() {
        val active = service
        service = null
        runCatching { active?.stop() }
        runCatching { active?.shutdown() }
        runCatching { recognizer?.close() }
        runCatching { model?.close() }
        recognizer = null
        model = null
    }

    override fun close() = stop()
}
