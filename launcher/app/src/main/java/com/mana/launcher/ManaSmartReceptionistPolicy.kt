package com.mana.launcher

import java.time.Duration

/**
 * Conservative, privacy-first call-screening policy.
 *
 * The Android CallScreeningService must pass calls through immediately. This policy
 * only decides whether a local unknown-caller notification is appropriate; it never
 * answers, rejects, records, delays or sends call data to a network service.
 */
data class ManaReceptionistSettings(
    val personality: String = "playful",
    val autoAnswerDelay: Duration = Duration.ofSeconds(10),
    val summarizeCalls: Boolean = true,
    val handleUnknownNumbers: Boolean = true
) {
    init {
        require(personality in setOf("playful", "calm", "formal", "friendly"))
        require(!autoAnswerDelay.isNegative && autoAnswerDelay <= Duration.ofSeconds(60))
    }
}

data class ManaReceptionistDecision(
    val unknownCaller: Boolean,
    val shouldSummarize: Boolean,
    val personality: String
)

class ManaSmartReceptionistPolicy(
    private val settings: ManaReceptionistSettings
) {
    fun onIncomingCall(numberKnown: Boolean): ManaReceptionistDecision =
        ManaReceptionistDecision(
            unknownCaller = !numberKnown && settings.handleUnknownNumbers,
            shouldSummarize = false,
            personality = settings.personality
        )
}
