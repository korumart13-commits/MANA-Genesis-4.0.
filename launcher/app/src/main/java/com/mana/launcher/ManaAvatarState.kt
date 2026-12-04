package com.mana.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Observable interaction state shared by the assistant screen, preview and floating avatar.
 * The model only uses clips that are present in the shipped glTF assets.
 */
object ManaAvatarState {
    var isSpeaking by mutableStateOf(false)
    var isListening by mutableStateOf(false)
    var isThinking by mutableStateOf(false)
    var expressionIndex by mutableIntStateOf(0)

    /** Current glTF clip; kept in one place so all renderers react identically. */
    val animationName: String
        get() = when {
            isSpeaking -> "Speaking"
            isListening -> "Playful"
            expressionIndex == 1 -> "Happy"
            expressionIndex == 2 -> "Playful"
            else -> "Idle"
        }

    /** Short status for UI/accessibility; thinking deliberately uses the available Idle clip. */
    val statusLabel: String
        get() = when {
            isSpeaking -> "Говорю"
            isListening -> "Слушаю тебя"
            isThinking -> "Обдумываю ответ"
            expressionIndex == 1 -> "Рада тебя видеть"
            expressionIndex == 2 -> "Я здесь"
            else -> "Рядом"
        }

    /** Touch, tap or drag: acknowledge the user without interrupting active speech. */
    fun onUserInteraction() {
        if (!isSpeaking && !isListening && !isThinking) expressionIndex = 2
    }

    fun beginListening() {
        isSpeaking = false
        isThinking = false
        isListening = true
        expressionIndex = 2
    }

    fun beginThinking() {
        isSpeaking = false
        isListening = false
        isThinking = true
        expressionIndex = 0
    }

    fun responseReady() {
        isListening = false
        isThinking = false
        isSpeaking = false
        expressionIndex = 1
    }

    fun beginSpeaking() {
        isListening = false
        isThinking = false
        isSpeaking = true
    }

    fun finishSpeaking() {
        isSpeaking = false
        if (!isListening && !isThinking) expressionIndex = 1
    }

    fun returnToIdle() {
        isSpeaking = false
        isListening = false
        isThinking = false
        expressionIndex = 0
    }
}
