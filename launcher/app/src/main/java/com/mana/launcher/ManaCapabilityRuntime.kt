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
