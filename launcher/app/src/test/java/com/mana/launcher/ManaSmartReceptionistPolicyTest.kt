package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class ManaSmartReceptionistPolicyTest {
    @Test
    fun unknownCallerCanTriggerLocalNotificationWithoutAnsweringOrRecording() {
        val settings = ManaReceptionistSettings(
            personality = "playful",
            autoAnswerDelay = Duration.ofSeconds(10),
            summarizeCalls = true,
            handleUnknownNumbers = true
        )

        val decision = ManaSmartReceptionistPolicy(settings).onIncomingCall(numberKnown = false)

        assertTrue(decision.unknownCaller)
        assertFalse(decision.shouldSummarize)
        assertEquals("playful", decision.personality)
    }

    @Test
    fun knownCallerDoesNotTriggerUnknownCallerNotification() {
        val decision = ManaSmartReceptionistPolicy(ManaReceptionistSettings())
            .onIncomingCall(numberKnown = true)

        assertFalse(decision.unknownCaller)
    }

    @Test
    fun unknownCallerHandlingCanBeDisabled() {
        val decision = ManaSmartReceptionistPolicy(
            ManaReceptionistSettings(handleUnknownNumbers = false)
        ).onIncomingCall(numberKnown = false)

        assertFalse(decision.unknownCaller)
    }

    @Test(expected = IllegalArgumentException::class)
    fun receptionistDelayCannotExceedSixtySeconds() {
        ManaReceptionistSettings(autoAnswerDelay = Duration.ofSeconds(61))
    }
}
