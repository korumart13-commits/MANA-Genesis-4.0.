package com.mana.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Process-wide UI state shared by the assistant screen and the floating avatar. */
object ManaAvatarState {
    var isSpeaking by mutableStateOf(false)
    var expressionIndex by mutableIntStateOf(0)

    /** One mapping for the home screen, Avatar Studio and floating SceneView overlay. */
    fun animationFor(speaking: Boolean, expression: Int): String = when {
        speaking || expression == 3 -> "Speaking"
        expression == 1 -> "Happy"
        expression == 2 -> "Playful"
        else -> "Idle"
    }
}
