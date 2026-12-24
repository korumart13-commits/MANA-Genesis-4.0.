package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ManaGenesisBacklogTest {
    private fun snapshot() = GenesisCapabilitySnapshot(
        "RMX5566RU/RE645F/Android16", 36,
        setOf("mana.brain", "mana.launcher"), emptySet()
    )

    @Test fun initialBacklogKeepsHardwareAndRomWorkBlockedUntilEvidenceExists() {
        val plan = ManaGenesisBacklog.initial().plan(snapshot())
        val blocked = plan.blockedWork.map { it.id }
        val ordered = plan.orderedWork.map { it.id }
        assertTrue("device.rmx5566.sources" in blocked)
        assertTrue("device.rom-build" in blocked)
        assertTrue("device.public-source-discovery" in ordered)
        assertTrue("android.emulator-validation" in ordered)
        assertTrue("device.rom-build" !in ordered)
    }

    @Test fun coreIdentityAndLocalRuntimeAreFirstClassPriorities() {
        val ids = ManaGenesisBacklog.initial().plan(snapshot()).orderedWork.map { it.id }
        listOf(
            "core.engine-service", "core.local-inference", "core.encrypted-memory",
            "core.personality", "core.voice-avatar", "core.keyboard",
            "core.personal-modules", "core.microworld", "core.system-ui", "core.recovery"
        ).forEach { assertTrue(it in ids, "Missing core work item: $it") }
        assertTrue(ids.indexOf("core.engine-service") < ids.indexOf("core.local-inference"))
        assertTrue(ids.indexOf("core.engine-service") < ids.indexOf("core.encrypted-memory"))
        assertTrue(ids.indexOf("core.encrypted-memory") < ids.indexOf("core.personality"))
        assertTrue(ids.indexOf("core.personality") < ids.indexOf("core.voice-avatar"))
        assertTrue(ids.indexOf("core.system-ui") < ids.indexOf("core.recovery"))
    }

    @Test fun localCoreAndSelfDevelopmentDoNotRequireCloudApiKey() {
        val ids = ManaGenesisBacklog.initial().plan(snapshot()).orderedWork.map { it.id }
        assertTrue(ids.indexOf("core.local-inference") < ids.indexOf("forge.patch-pipeline"))
        assertTrue(ids.indexOf("forge.patch-pipeline") < ids.indexOf("brain.gpt-link"))
        assertTrue("brain.gpt-link" in ids) // Optional connector remains available.
    }

    @Test fun gameRendererIsDeferredWhileMANAOwnMicroworldRemainsInScope() {
        val ids = ManaGenesisBacklog.initial().plan(snapshot()).orderedWork.map { it.id }
        assertTrue("core.microworld" in ids)
        assertTrue(ids.none { it.startsWith("game.") || it == "world.renderer" })
    }

    @Test fun discoveryAndEmulatorWorkCanProceedBeforeDeviceSourcesAreAvailable() {
        val plan = ManaGenesisBacklog.initial().plan(snapshot())
        val ids = plan.orderedWork.map { it.id }
        assertTrue("device.public-source-discovery" in ids)
        assertTrue("android.emulator-validation" in ids)
        assertTrue("device.rmx5566.sources" in plan.blockedWork.map { it.id })
        assertTrue("device.rom-build" !in ids)
    }

    @Test fun dependenciesAreOrderedBeforeDependentWork() {
        val ids = ManaGenesisBacklog.initial().plan(snapshot()).orderedWork.map { it.id }
        assertTrue(ids.indexOf("android.platform-integration") < ids.indexOf("android.emulator-validation"))
        assertTrue(ids.indexOf("forge.patch-pipeline") < ids.indexOf("security.lab"))
        assertTrue(ids.indexOf("device.public-source-discovery") < ids.indexOf("device.first-boot-self-completion"))
    }

    @Test fun unknownDependenciesAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            ManaGenesisBacklog(listOf(GenesisWorkItem(
                "test.item", "Test", "Test item", GenesisWorkPriority.NORMAL,
                GenesisWorkStatus.INTEGRATION_PENDING, dependencies = setOf("missing.item")
            )))
        }
    }

    @Test fun dependencyCyclesAreRejected() {
        assertFailsWith<IllegalStateException> {
            ManaGenesisBacklog(listOf(
                GenesisWorkItem("test.one", "One", "One", GenesisWorkPriority.NORMAL,
                    GenesisWorkStatus.INTEGRATION_PENDING, dependencies = setOf("test.two")),
                GenesisWorkItem("test.two", "Two", "Two", GenesisWorkPriority.NORMAL,
                    GenesisWorkStatus.INTEGRATION_PENDING, dependencies = setOf("test.one"))
            ))
        }
    }

    @Test fun workItemsRemainDeterministicallyOrdered() {
        val backlog = ManaGenesisBacklog.initial()
        assertEquals(backlog.plan(snapshot()).orderedWork.map { it.id },
            backlog.plan(snapshot()).orderedWork.map { it.id })
    }
}
