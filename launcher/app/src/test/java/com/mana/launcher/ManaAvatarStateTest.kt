package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ManaAvatarStateTest {
    @Before
    fun resetAvatar() {
        ManaAvatarState.returnToIdle()
    }

    @Test
    fun idleAndTouchSelectAvailableAnimationClips() {
        assertEquals("Idle", ManaAvatarState.animationName)
        assertEquals("Рядом", ManaAvatarState.statusLabel)

        ManaAvatarState.onUserInteraction()

        assertEquals("Playful", ManaAvatarState.animationName)
        assertEquals("Я здесь", ManaAvatarState.statusLabel)
    }

    @Test
    fun listeningAndThinkingHaveDistinctObservableStates() {
        ManaAvatarState.beginListening()
        assertEquals("Playful", ManaAvatarState.animationName)
        assertEquals("Слушаю тебя", ManaAvatarState.statusLabel)

        ManaAvatarState.beginThinking()
        assertEquals("Idle", ManaAvatarState.animationName)
        assertEquals("Обдумываю ответ", ManaAvatarState.statusLabel)
    }

    @Test
    fun speechOverridesExpressionsAndFinishesWithHappyReaction() {
        ManaAvatarState.onUserInteraction()
        ManaAvatarState.beginSpeaking()
        assertEquals("Speaking", ManaAvatarState.animationName)
        assertEquals("Говорю", ManaAvatarState.statusLabel)

        ManaAvatarState.finishSpeaking()
        assertEquals("Happy", ManaAvatarState.animationName)
        assertEquals("Рада тебя видеть", ManaAvatarState.statusLabel)
    }

    @Test
    fun newerInteractionStatesReplacePreviousStates() {
        ManaAvatarState.beginListening()
        ManaAvatarState.beginThinking()
        ManaAvatarState.beginSpeaking()
        assertEquals("Speaking", ManaAvatarState.animationName)

        ManaAvatarState.returnToIdle()
        assertEquals("Idle", ManaAvatarState.animationName)
        assertEquals("Рядом", ManaAvatarState.statusLabel)
    }
}
