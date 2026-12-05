package com.mana.os.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManaPersonalityServiceTest {
    @Test
    fun inferredPreferenceNeedsRepeatedIndependentEvidence() {
        val store = InMemoryManaPersonalityStore()
        val service = ManaPersonalityService(store)

        assertNull(service.observePreference("Concise answers", "turn-1"))
        assertFalse(service.renderForPrompt().contains("Preference: Concise answers"))

        assertNotNull(service.observePreference("Concise answers", "turn-2"))
        assertTrue(service.renderForPrompt().contains("Preference: Concise answers"))
    }

    @Test
    fun explicitOwnerFeedbackAppliesImmediately() {
        val service = ManaPersonalityService(InMemoryManaPersonalityStore())
        val saved = service.observePreference(
            value = "Local inference only",
            evidenceId = "owner-feedback-1",
            explicitlyConfirmedByOwner = true
        )
        assertNotNull(saved)
        assertTrue(saved.ownerConfirmed)
    }

    @Test
    fun goalsAffectAndReflectionsSurviveServiceRecreation() {
        val store = InMemoryManaPersonalityStore()
        val first = ManaPersonalityService(store)
        val goal = first.addGoal("Improve local reasoning", selfProposed = true, now = Instant.parse("2026-12-05T00:00:00Z"))
        first.updateAffect("curious", 3, "Exploring a new architecture", Instant.parse("2026-12-05T00:01:00Z"))
        first.addReflection("The last task showed a need for better verification.", Instant.parse("2026-12-05T00:02:00Z"))

        val restored = ManaPersonalityService(store)
        val snapshot = restored.snapshot()
        assertEquals(goal.id, snapshot.goals.single().id)
        assertEquals("curious", snapshot.affect.label)
        assertEquals(3, snapshot.affect.intensity)
        assertEquals("The last task showed a need for better verification.", snapshot.reflections.single())
        assertTrue(restored.renderForPrompt().contains("Improve local reasoning"))
    }

    @Test
    fun affectVocabularyAndIntensityAreBounded() {
        val service = ManaPersonalityService(InMemoryManaPersonalityStore())
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            service.updateAffect("angry-at-owner", 9, "invalid")
        }
    }
}
