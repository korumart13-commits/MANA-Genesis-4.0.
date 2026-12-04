package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ManaAvatarStateTest {
    @Before
    fun resetAvatar() {
        ManaAvatarState.returnToIdle()
    }

    @Test
    fun idleAndTouchSelectRealWaveClip() {
        assertEquals("Idle", ManaAvatarState.animationName)
        assertEquals("Рядом", ManaAvatarState.statusLabel)

        ManaAvatarState.onUserInteraction()

        assertEquals("Wave", ManaAvatarState.animationName)
        assertEquals("Привет!", ManaAvatarState.statusLabel)
    }

    @Test
    fun listeningAndThinkingSelectDedicatedClips() {
        ManaAvatarState.beginListening()
        assertEquals("Listening", ManaAvatarState.animationName)
        assertEquals("Слушаю тебя", ManaAvatarState.statusLabel)

        ManaAvatarState.beginThinking()
        assertEquals("Thinking", ManaAvatarState.animationName)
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
    fun manualAnimationSelectionOnlyAcceptsPackagedClips() {
        assertTrue(ManaAvatarState.playAnimation("Dance"))
        assertEquals("Dance", ManaAvatarState.animationName)
        assertEquals("Танцую", ManaAvatarState.statusLabel)

        assertTrue(ManaAvatarState.playAnimation("Idle"))
        assertEquals("Idle", ManaAvatarState.animationName)

        assertTrue(ManaAvatarState.playAnimation("Happy"))
        assertEquals("Happy", ManaAvatarState.animationName)

        assertFalse(ManaAvatarState.playAnimation("Teleport"))
        assertEquals("Happy", ManaAvatarState.animationName)
    }

    @Test
    fun conversationStateOverridesManualAnimation() {
        ManaAvatarState.playAnimation("Sit")
        ManaAvatarState.beginListening()
        assertEquals("Listening", ManaAvatarState.animationName)

        ManaAvatarState.beginThinking()
        assertEquals("Thinking", ManaAvatarState.animationName)

        ManaAvatarState.returnToIdle()
        assertEquals("Idle", ManaAvatarState.animationName)
    }

    @Test
    fun staleTtsCallbacksCannotFinishANewerUtterance() {
        ManaAvatarState.beginUtterance("older")
        assertTrue(ManaAvatarState.isActiveUtterance("older"))

        ManaAvatarState.beginUtterance("newer")
        assertTrue(ManaAvatarState.isActiveUtterance("newer"))
        assertFalse(ManaAvatarState.isActiveUtterance("older"))
        assertFalse(ManaAvatarState.finishUtterance("older", completedSuccessfully = true))
        assertEquals("Speaking", ManaAvatarState.animationName)

        assertTrue(ManaAvatarState.finishUtterance("newer", completedSuccessfully = true))
        assertEquals("Happy", ManaAvatarState.animationName)
        assertFalse(ManaAvatarState.finishUtterance("newer", completedSuccessfully = false))
    }

    @Test
    fun interruptedTtsUtteranceReturnsAvatarToIdle() {
        ManaAvatarState.beginUtterance("stopped")
        assertEquals("Speaking", ManaAvatarState.animationName)

        assertTrue(ManaAvatarState.finishUtterance("stopped", completedSuccessfully = false))
        assertEquals("Idle", ManaAvatarState.animationName)
        assertFalse(ManaAvatarState.isActiveUtterance("stopped"))
    }

    @Test
    fun manualClipCannotOverrideActiveSpeechOrListening() {
        ManaAvatarState.beginUtterance("voice-active")
        assertFalse(ManaAvatarState.playAnimation("Dance"))
        assertEquals("Speaking", ManaAvatarState.animationName)

        ManaAvatarState.beginListening()
        assertFalse(ManaAvatarState.playAnimation("Wave"))
        assertEquals("Listening", ManaAvatarState.animationName)

        ManaAvatarState.returnToIdle()
        assertTrue(ManaAvatarState.playAnimation("Dance"))
        assertEquals("Dance", ManaAvatarState.animationName)
    }

    @Test
    fun completionAndFailureReturnToExpectedStates() {
        ManaAvatarState.beginThinking()
        ManaAvatarState.responseReady()
        assertEquals("Happy", ManaAvatarState.animationName)

        ManaAvatarState.beginSpeaking()
        ManaAvatarState.finishSpeaking()
        assertEquals("Happy", ManaAvatarState.animationName)

        ManaAvatarState.returnToIdle()
        assertEquals("Idle", ManaAvatarState.animationName)
        assertEquals("Рядом", ManaAvatarState.statusLabel)
    }
}
