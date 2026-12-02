package com.mana.launcher

import android.content.Context
import com.mana.brain.ManaAccessMechanism
import com.mana.brain.ManaCapabilityDescriptor
import com.mana.brain.ManaCapabilityExecutor
import com.mana.brain.ManaCapabilityRegistry
import com.mana.brain.ManaCapabilityStatus

/**
 * Read-only bridge from the project-owned capability registry to the Android runtime.
 *
 * This first integration deliberately exposes status inventory only. It does not register
 * device-changing executors; those require individually reviewed handlers and owner consent.
 */
class ManaCapabilityRuntime(context: Context) {
    private val registry = ManaCapabilityRegistry(
        AndroidManaCapabilityAccess(context)
    )

    init {
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "mana.capabilities.inspect",
            title = "Probe MANA capability registry access",
            mechanism = ManaAccessMechanism.ANDROID_PUBLIC_API
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.permissions.inspect",
            title = "Probe Android permission state",
            mechanism = ManaAccessMechanism.ANDROID_PUBLIC_API
        )))

        // Concrete, read-only probes. Android grants are observed, never requested here.
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.overlay.display",
            title = "Probe permission for floating avatar overlay",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:overlay")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.usage.inspect",
            title = "Probe permission for usage statistics",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:usage_stats")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.settings.write",
            title = "Probe permission for system settings access",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:write_settings")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.audio.capture",
            title = "Probe microphone permission",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.RECORD_AUDIO")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.contacts.read",
            title = "Probe contacts permission",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.READ_CONTACTS")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.notifications.post",
            title = "Probe notification permission",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.POST_NOTIFICATIONS")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.bluetooth.connect",
            title = "Probe Bluetooth connection permission",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.BLUETOOTH_CONNECT")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.owner.device",
            title = "Probe Device Owner provisioning state",
            mechanism = ManaAccessMechanism.DEVICE_OWNER,
            requiredGrants = setOf("device_owner:managed_device")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.owner.adb",
            title = "Probe owner-authorized ADB session",
            mechanism = ManaAccessMechanism.ADB_DEBUG_SESSION,
            requiredGrants = setOf("adb:debug_session")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.platform.signed",
            title = "Probe platform signature state",
            mechanism = ManaAccessMechanism.PLATFORM_SIGNED_SERVICE,
            requiredGrants = setOf("platform:signature")
        )))
    }

    fun snapshot(): List<ManaCapabilityStatus> = registry.snapshot()

    private class ReadOnlyCapability(
        override val descriptor: ManaCapabilityDescriptor
    ) : ManaCapabilityExecutor {
        override suspend fun execute(input: String): String {
            require(input.isBlank()) { "Read-only access probes do not accept commands." }
            throw UnsupportedOperationException(
                "This entry reports Android access state only; no action handler is implemented."
            )
        }
    }
}
