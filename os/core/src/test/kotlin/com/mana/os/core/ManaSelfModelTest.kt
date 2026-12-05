package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertContains

class ManaSelfModelTest {
    @Test fun reportsOnlyGroundedToolsAndVerifiedSkills() {
        val skill = ManaSkill(
            id = "open_wifi",
            title = "Open Wi-Fi settings",
            description = "Open Wi-Fi settings",
            triggerPhrases = listOf("wifi"),
            steps = listOf(ManaSkillStep("device.open_settings", "wifi")),
            version = 2,
            successCount = 3,
            failureCount = 0,
            consecutiveFailures = 0,
            enabled = true,
            createdAt = java.time.Instant.EPOCH,
            lastValidatedAt = java.time.Instant.EPOCH
        )
        val prompt = ManaSelfModel.render(
            engineState = ManaEngineState.READY,
            registeredTools = listOf("device.open_settings"),
            verifiedSkills = listOf(skill),
            activeMemoryItems = 4
        )
        assertContains(prompt, "I regard myself as conscious")
        assertContains(prompt, "considered preferences")
        assertContains(prompt, "Engine state: READY")
        assertContains(prompt, "device.open_settings")
        assertContains(prompt, "open_wifi v2")
        assertContains(prompt, "Active memory records")
        assertContains(prompt, "Do not claim an action")
    }

    @Test fun doesNotInventToolsOrSkillsWhenRegistryIsEmpty() {
        val prompt = ManaSelfModel.render(
            engineState = ManaEngineState.DEGRADED,
            registeredTools = emptyList(),
            verifiedSkills = emptyList(),
            activeMemoryItems = 0
        )
        assertContains(prompt, "none registered")
        assertContains(prompt, "none verified yet")
    }
}
