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
            title = "Inspect MANA capability registry",
            mechanism = ManaAccessMechanism.ANDROID_PUBLIC_API
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.permissions.inspect",
            title = "Inspect Android permission state",
            mechanism = ManaAccessMechanism.ANDROID_PUBLIC_API
        )))

        // Concrete, read-only probes. Android grants are observed, never requested here.
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.overlay.display",
            title = "Display floating avatar over other apps",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:overlay")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.usage.inspect",
            title = "Read app usage statistics",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:usage_stats")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.settings.write",
            title = "Write permitted system settings",
            mechanism = ManaAccessMechanism.SPECIAL_APP_ACCESS,
            requiredGrants = setOf("special:write_settings")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.audio.capture",
            title = "Capture microphone audio",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.RECORD_AUDIO")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.contacts.read",
            title = "Read contacts",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.READ_CONTACTS")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.notifications.post",
            title = "Post notifications",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.POST_NOTIFICATIONS")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "android.bluetooth.connect",
            title = "Connect to Bluetooth devices",
            mechanism = ManaAccessMechanism.RUNTIME_PERMISSION,
            requiredGrants = setOf("android.permission.BLUETOOTH_CONNECT")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.owner.device",
            title = "Device Owner provisioning",
            mechanism = ManaAccessMechanism.DEVICE_OWNER,
            requiredGrants = setOf("device_owner:managed_device")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.owner.adb",
            title = "Owner-authorized ADB debug session",
            mechanism = ManaAccessMechanism.ADB_DEBUG_SESSION,
            requiredGrants = setOf("adb:debug_session")
        )))
        registry.register(ReadOnlyCapability(ManaCapabilityDescriptor(
            id = "system.platform.signed",
            title = "Platform-signed system service access",
            mechanism = ManaAccessMechanism.PLATFORM_SIGNED_SERVICE,
            requiredGrants = setOf("platform:signature")
        )))
    }

    fun snapshot(): List<ManaCapabilityStatus> = registry.snapshot()

    private class ReadOnlyCapability(
        override val descriptor: ManaCapabilityDescriptor
    ) : ManaCapabilityExecutor {
        override suspend fun execute(input: String): String {
            require(input.isBlank()) { "Read-only inventory does not accept commands." }
            return descriptor.id
        }
    }
}
