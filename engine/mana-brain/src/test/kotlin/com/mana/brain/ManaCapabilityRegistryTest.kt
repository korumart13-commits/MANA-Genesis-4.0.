package com.mana.brain

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ManaCapabilityRegistryTest {
    private class FakeAccess : ManaCapabilityAccess {
        val unsupported = mutableSetOf<String>()
        val missing = mutableMapOf<String, Set<String>>()
        val confirmed = mutableSetOf<String>()
        override fun isSupported(descriptor: ManaCapabilityDescriptor) =
            descriptor.id !in unsupported
        override fun missingGrants(descriptor: ManaCapabilityDescriptor) =
            missing[descriptor.id].orEmpty()
        override fun hasOwnerConfirmation(capabilityId: String) =
            capabilityId in confirmed
    }

    private class FakeExecutor(
        override val descriptor: ManaCapabilityDescriptor
    ) : ManaCapabilityExecutor {
        var calls = 0
        override suspend fun execute(input: String): String {
            calls++
            return "ok:$input"
        }
    }

    @Test
    fun permissionMustActuallyBeGrantedBeforeExecution() = runBlocking {
        val access = FakeAccess()
        val executor = FakeExecutor(
            ManaCapabilityDescriptor(
                "device.read_status",
                "Read device status",
                ManaAccessMechanism.RUNTIME_PERMISSION,
                requiredGrants = setOf("android.permission.BLUETOOTH_CONNECT")
            )
        )
        access.missing[executor.descriptor.id] = setOf("android.permission.BLUETOOTH_CONNECT")
        val registry = ManaCapabilityRegistry(access)
        registry.register(executor)

        assertEquals(
            ManaCapabilityAvailability.PERMISSION_REQUIRED,
            registry.status(executor.descriptor.id).availability
        )
        assertThrows(ManaCapabilityDeniedException::class.java) {
            runBlocking { registry.execute(executor.descriptor.id, "status") }
        }
        assertEquals(0, executor.calls)
    }

    @Test
    fun consequentialActionRequiresExplicitOwnerConfirmation() = runBlocking {
        val access = FakeAccess()
        val executor = FakeExecutor(
            ManaCapabilityDescriptor(
                "updates.install_package",
                "Install an update",
                ManaAccessMechanism.ANDROID_PUBLIC_API,
                risk = ManaCapabilityRisk.EXTERNAL_SIDE_EFFECT
            )
        )
        val registry = ManaCapabilityRegistry(access)
        registry.register(executor)

        assertEquals(
            ManaCapabilityAvailability.OWNER_CONFIRMATION_REQUIRED,
            registry.status(executor.descriptor.id).availability
        )
        assertThrows(ManaCapabilityDeniedException::class.java) {
            runBlocking { registry.execute(executor.descriptor.id, "package") }
        }
        access.confirmed += executor.descriptor.id
        assertEquals("ok:package", registry.execute(executor.descriptor.id, "package"))
        assertEquals(1, executor.calls)
    }

    @Test
    fun unsupportedPrivilegedMechanismIsReportedNotEmulated() {
        val access = FakeAccess()
        val executor = FakeExecutor(
            ManaCapabilityDescriptor(
                "system.manage_device",
                "Manage device",
                ManaAccessMechanism.DEVICE_OWNER
            )
        )
        access.unsupported += executor.descriptor.id
        val registry = ManaCapabilityRegistry(access)
        registry.register(executor)

        val status = registry.status(executor.descriptor.id)
        assertEquals(ManaCapabilityAvailability.UNSUPPORTED, status.availability)
        assertTrue(status.detail!!.contains("does not expose"))
    }

    @Test
    fun duplicateCapabilityIdsAreRejected() {
        val access = FakeAccess()
        val registry = ManaCapabilityRegistry(access)
        val descriptor = ManaCapabilityDescriptor(
            "memory.search",
            "Search memory",
            ManaAccessMechanism.ANDROID_PUBLIC_API
        )
        registry.register(FakeExecutor(descriptor))
        assertThrows(IllegalArgumentException::class.java) {
            registry.register(FakeExecutor(descriptor))
        }
    }

    @Test
    fun unregisteredCapabilitiesNeverExecute() = runBlocking {
        val registry = ManaCapabilityRegistry(FakeAccess())
        val error = assertThrows(ManaCapabilityDeniedException::class.java) {
            runBlocking { registry.execute("device.hidden_action", "run") }
        }
        assertEquals(ManaCapabilityAvailability.BLOCKED, error.availability)
    }
    @Test
    fun statusOnlyProbeNeverPretendsToExecuteTheProductAction() = runBlocking {
        val descriptor = ManaCapabilityDescriptor(
            "android.contacts.read",
            "Probe contacts permission",
            ManaAccessMechanism.RUNTIME_PERMISSION
        )
        val registry = ManaCapabilityRegistry(FakeAccess())
        registry.register(ManaCapabilityProbe(descriptor))

        assertEquals(ManaCapabilityAvailability.AVAILABLE, registry.status(descriptor.id).availability)
        assertThrows(UnsupportedOperationException::class.java) {
            runBlocking { registry.execute(descriptor.id, "") }
        }
    }

    @Test
    fun inputAboveConfiguredLimitIsRejectedBeforeDispatch() = runBlocking {
        val executor = FakeExecutor(
            ManaCapabilityDescriptor(
                "memory.search",
                "Search memory",
                ManaAccessMechanism.ANDROID_PUBLIC_API
            )
        )
        val registry = ManaCapabilityRegistry(FakeAccess(), maxInputChars = 4)
        registry.register(executor)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { registry.execute(executor.descriptor.id, "12345") }
        }
        assertEquals(0, executor.calls)
    }

    @Test
    fun ownerConfirmationIsRecheckedImmediatelyBeforeDispatch() = runBlocking {
        var confirmationChecks = 0
        val access = object : ManaCapabilityAccess {
            override fun isSupported(descriptor: ManaCapabilityDescriptor) = true
            override fun missingGrants(descriptor: ManaCapabilityDescriptor) = emptySet<String>()
            override fun hasOwnerConfirmation(capabilityId: String): Boolean =
                ++confirmationChecks == 1
        }
        val executor = FakeExecutor(
            ManaCapabilityDescriptor(
                "updates.install_package",
                "Install update",
                ManaAccessMechanism.ANDROID_PUBLIC_API,
                risk = ManaCapabilityRisk.EXTERNAL_SIDE_EFFECT
            )
        )
        val registry = ManaCapabilityRegistry(access)
        registry.register(executor)

        assertThrows(ManaCapabilityDeniedException::class.java) {
            runBlocking { registry.execute(executor.descriptor.id, "package") }
        }
        assertEquals(0, executor.calls)
        assertEquals(2, confirmationChecks)
    }

}
