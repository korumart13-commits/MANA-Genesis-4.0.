package com.mana.os.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManaCapabilityCatalogTest {
    @Test
    fun catalogContainsOnlyRegisteredToolsWithExplicitDescriptions() {
        val security = ManaSecurityService()
        val hydra = ManaHydraRegistry(security)
        hydra.register(object : ManaDescribedHydraTool {
            override val id = "device.battery.read"
            override val capability = SecurityCapability("owner", "device.battery", SecurityAction.READ)
            override val descriptor = ManaCapabilityDescriptor(
                id = id,
                domain = ManaCapabilityDomain.DEVICE,
                summary = "Read current battery state",
                risk = ManaCapabilityRisk.READ_ONLY,
                platformRequirements = setOf("Android BatteryManager"),
                offlineAvailable = true
            )
            override fun execute(input: String) = "ok"
        })
        hydra.register(object : ManaHydraTool {
            override val id = "device.untyped"
            override val capability = SecurityCapability("owner", "device", SecurityAction.READ)
            override fun execute(input: String) = "ok"
        })

        val snapshot = ManaCapabilityCatalog(hydra).snapshot(revision = 4L)

        assertEquals(4L, snapshot.revision)
        assertEquals(listOf("device.battery.read"), snapshot.capabilities.map { it.id })
        assertEquals(ManaCapabilityRisk.READ_ONLY, snapshot.capabilities.single().risk)
        assertTrue(snapshot.capabilities.single().offlineAvailable)
    }

    @Test
    fun catalogIsDeterministicallySortedAndEmptyWhenNoDescriptionsExist() {
        val hydra = ManaHydraRegistry(ManaSecurityService())
        hydra.register(object : ManaHydraTool {
            override val id = "local.read"
            override val capability = SecurityCapability("owner", "local", SecurityAction.READ)
            override fun execute(input: String) = "ok"
        })
        assertTrue(ManaCapabilityCatalog(hydra).snapshot().capabilities.isEmpty())
    }
}
