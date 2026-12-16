package com.mana.brain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ManaInfantCoreTest {
    @Test
    fun baseSystemsExistInOneCoreFromFirstBoot() {
        val core = ManaInfantCore()
        assertEquals(0L, core.snapshot().processedSignals)
        assertTrue(ManaInfantCore.defaultSubsystems().map { it.id }.containsAll(
            listOf("perception", "attention", "affect", "goal-formation", "association-learning")
        ))
    }

    @Test
    fun observationsUpdateSharedMemoryAttentionAffectAndGoalState() {
        val core = ManaInfantCore()
        val state = core.observe(
            InfantSignal(
                content = "Изучи устройство мира",
                modality = InfantModality.TEXT,
                importance = 0.8,
                timestampMs = 100L
            )
        )
        assertEquals(1L, state.processedSignals)
        assertEquals(1, state.recentMemories.size)
        assertEquals("Изучи устройство мира", state.attention?.content)
        assertNotNull(state.activeGoal)
        assertEquals("Understand: Изучи устройство мира", state.activeGoal?.description)
        assertTrue(state.affect.arousal > 0.0)
        assertTrue(state.affect.curiosity > 0.0)
    }

    @Test
    fun memoryRemainsBounded() {
        val core = ManaInfantCore(memoryCapacity = 2)
        repeat(3) { index ->
            core.observe(InfantSignal(content = "event-$index", timestampMs = index.toLong()))
        }
        assertEquals(listOf("event-1", "event-2"), core.snapshot().recentMemories.map { it.content })
        assertEquals(3L, core.snapshot().processedSignals)
    }
}
