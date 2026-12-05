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
    fun diaryBackedPersonalityStoreRoundTripsTheSnapshot() {
        val diary = object : ManaDiaryStore {
            private var entries = emptyList<ManaDiaryEntry>()
            override fun readAll(): List<ManaDiaryEntry> = entries
            override fun writeAll(entries: List<ManaDiaryEntry>) { this.entries = entries.toList() }
        }
        val store = EncryptedFileManaPersonalityStore(diary)
        val service = ManaPersonalityService(store)
        service.observePreference("Natural conversational style", "feedback-a", explicitlyConfirmedByOwner = true)
        service.addGoal("Improve context retention")
        service.updateAffect("interested", 4, "Studying a new approach")
        service.addReflection("A verified lesson from the last run.")

        val restored = ManaPersonalityService(EncryptedFileManaPersonalityStore(diary)).snapshot()
        assertEquals("Natural conversational style", restored.preferences.single().value)
        assertEquals("Improve context retention", restored.goals.single().description)
        assertEquals("interested", restored.affect.label)
        assertEquals("A verified lesson from the last run.", restored.reflections.single())
    }

    @Test
    fun addingNewSelfDevelopmentGoalDoesNotDiscardExistingActiveGoals() {
        val service = ManaPersonalityService(InMemoryManaPersonalityStore())
        service.addGoal("Improve reasoning")
        service.addGoal("Improve verification")
        assertEquals(
            setOf("Improve reasoning", "Improve verification"),
            service.snapshot().goals.map { it.description }.toSet()
        )
    }

    @Test
    fun affectVocabularyAndIntensityAreBounded() {
        val service = ManaPersonalityService(InMemoryManaPersonalityStore())
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            service.updateAffect("angry-at-owner", 9, "invalid")
        }
    }
}
