package com.mana.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Observable interaction and animation state shared by Android avatar renderers.
 * Every selected clip is present in all six bundled MANA glTF outfits.
 */
object ManaAvatarState {
    private val manualClips = setOf("Idle", "Happy", "Playful", "Wave", "Walk", "Run", "Nod", "Laugh", "Dance", "Sit", "Surprised")

    private val manualLabels = mapOf(
        "Idle" to "Рядом",
        "Happy" to "Рада тебя видеть",
        "Playful" to "Игривое настроение",
        "Wave" to "Привет!",
        "Walk" to "Иду",
        "Run" to "Бегу",
        "Nod" to "Киваю",
        "Laugh" to "Смеюсь",
        "Dance" to "Танцую",
        "Sit" to "Сижу",
        "Surprised" to "Удивилась"
    )

    var isSpeaking by mutableStateOf(false)
    var isListening by mutableStateOf(false)
    var isThinking by mutableStateOf(false)
    var expressionIndex by mutableIntStateOf(0)
    var manualAnimationName by mutableStateOf<String?>(null)
        private set
    @Volatile private var activeUtteranceId: String? = null

    /** Current glTF clip; manual choices override automatic conversation states. */
    val animationName: String
        get() = manualAnimationName ?: when {
            isSpeaking -> "Speaking"
            isListening -> "Listening"
            isThinking -> "Thinking"
            expressionIndex == 1 -> "Happy"
            expressionIndex == 2 -> "Wave"
            else -> "Idle"
        }

    val statusLabel: String
        get() = manualAnimationName?.let { manualLabels[it] ?: it } ?: when {
            isSpeaking -> "Говорю"
            isListening -> "Слушаю тебя"
            isThinking -> "Обдумываю ответ"
            expressionIndex == 1 -> "Рада тебя видеть"
            expressionIndex == 2 -> "Привет!"
            else -> "Рядом"
        }

    /** Begin one TTS utterance; older callbacks must not affect a newer utterance. */
    fun beginUtterance(utteranceId: String) {
        require(utteranceId.isNotBlank())
        activeUtteranceId = utteranceId
        manualAnimationName = null
        isListening = false
        isThinking = false
        isSpeaking = true
    }

    fun isActiveUtterance(utteranceId: String?): Boolean =
        utteranceId != null && utteranceId == activeUtteranceId

    /** Returns false for stale callbacks from an utterance already replaced or cancelled. */
    fun finishUtterance(utteranceId: String?, completedSuccessfully: Boolean): Boolean {
        if (!isActiveUtterance(utteranceId)) return false
        activeUtteranceId = null
        isSpeaking = false
        isListening = false
        isThinking = false
        expressionIndex = if (completedSuccessfully) 1 else 0
        return true
    }

    /** Play an available full-body demonstration clip from the 3D preview. */
    fun playAnimation(name: String): Boolean {
        if (name !in manualClips) return false
        isSpeaking = false
        isListening = false
        isThinking = false
        expressionIndex = 0
        manualAnimationName = name
        return true
    }

    /** Touch, tap, drag or focus: acknowledge the user without interrupting active speech. */
    fun onUserInteraction() {
        manualAnimationName = null
        if (!isSpeaking && !isListening && !isThinking) expressionIndex = 2
    }

    fun beginListening() {
        activeUtteranceId = null
        manualAnimationName = null
        isSpeaking = false
        isThinking = false
        isListening = true
        expressionIndex = 2
    }

    fun beginThinking() {
        activeUtteranceId = null
        manualAnimationName = null
        isSpeaking = false
        isListening = false
        isThinking = true
        expressionIndex = 0
    }

    fun responseReady() {
        activeUtteranceId = null
        manualAnimationName = null
        isListening = false
        isThinking = false
        isSpeaking = false
        expressionIndex = 1
    }

    fun beginSpeaking() {
        manualAnimationName = null
        isListening = false
        isThinking = false
        isSpeaking = true
    }

    fun finishSpeaking() {
        activeUtteranceId = null
        isSpeaking = false
        if (!isListening && !isThinking) expressionIndex = 1
    }

    fun returnToIdle() {
        activeUtteranceId = null
        manualAnimationName = null
        isSpeaking = false
        isListening = false
        isThinking = false
        expressionIndex = 0
    }
}
