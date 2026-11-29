package com.mana.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class ManaAvatarDecisionPolicyTest {
    @Test
    fun playfulRequestsSelectPlayfulAnimation() {
        val decision = ManaAvatarDecisionPolicy.decide("Пошути и немного поддразни меня", "Вот забавная шутка 😏")
        assertEquals("Playful", decision.animationName)
        assertEquals(2, decision.expressionIndex)
    }

    @Test
    fun greetingsAndThanksSelectHappyAnimation() {
        val decision = ManaAvatarDecisionPolicy.decide("Привет, спасибо!", "Рада помочь.")
        assertEquals("Happy", decision.animationName)
        assertEquals(1, decision.expressionIndex)
    }

    @Test
    fun seriousRequestSuppressesPlayfulAnimation() {
        val decision = ManaAvatarDecisionPolicy.decide("Не шути, ответь серьёзно", "Поняла, объясняю по существу.")
        assertEquals("Idle", decision.animationName)
        assertEquals(0, decision.expressionIndex)
    }

    @Test
    fun ordinaryRequestUsesNeutralAnimation() {
        val decision = ManaAvatarDecisionPolicy.decide("Сколько будет два плюс два?", "Четыре.")
        assertEquals("Idle", decision.animationName)
    }
}
