package com.mana.brain

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManaInfantCoreDevelopmentTest {
    @Test
    fun cognitiveModulesCanBeInstalledIntoTheSameCore() {
        val core = ManaInfantCore()
        assertTrue("perception" in core.installedSubsystemIds())
        assertTrue("attention" in core.installedSubsystemIds())
        assertTrue("working_memory" in core.installedSubsystemIds())
        assertFalse("language" in core.installedSubsystemIds())

        assertTrue(core.installSubsystem(DevelopmentalCognitiveSubsystem("language")))
        assertFalse(core.installSubsystem(DevelopmentalCognitiveSubsystem("language")))
        assertTrue("language" in core.installedSubsystemIds())

        val result = core.observe(
            InfantSignal(
                content = "Изучи новый объект",
                modality = InfantModality.TEXT,
                source = "player",
                importance = 0.8,
                timestampMs = 10L
            )
        )
        assertTrue("language" in result.activeSubsystems)
        assertTrue(result.affect.curiosity > 0.25)
        assertTrue((result.moduleActivity["language"] ?: 0L) > 0L)
    }

    @Test
    fun actionResultsReachTheSameSharedCore() {
        val core = ManaInfantCore()
        core.installSubsystem(DevelopmentalCognitiveSubsystem("reflection"))
        val result = core.observe(
            InfantSignal(
                content = "Результат действия build_house: успешно",
                modality = InfantModality.ACTION_RESULT,
                source = "world_feedback",
                importance = 0.8,
                timestampMs = 20L
            )
        )
        assertTrue(result.affect.valence > 0.0)
    }
}
