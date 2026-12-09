package com.mana.os.core

/**
 * Human- and model-readable description of a registered MANA capability.
 * Android adapters should describe the platform permission/service they need;
 * this metadata never grants that permission by itself.
 */
enum class ManaCapabilityDomain {
    DEVICE, APPS, FILES, COMMUNICATION, CONTACTS, MEDIA, NETWORK, SYSTEM_UPDATE, ACCESSIBILITY
}

enum class ManaCapabilityRisk { READ_ONLY, LOCAL_WRITE, EXTERNAL_EFFECT, SYSTEM_CRITICAL }

data class ManaCapabilityDescriptor(
    val id: String,
    val domain: ManaCapabilityDomain,
    val summary: String,
    val risk: ManaCapabilityRisk,
    val platformRequirements: Set<String> = emptySet(),
    val offlineAvailable: Boolean = true
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(summary.isNotBlank() && summary.length <= 500)
        require(platformRequirements.size <= 16)
        require(platformRequirements.all { it.isNotBlank() && it.length <= 160 })
    }
}

/**
 * Optional descriptive contract for Hydra tools. Existing tools remain source-compatible
 * and receive conservative defaults until their Android adapter supplies real metadata.
 */
interface ManaDescribedHydraTool : ManaHydraTool {
    val descriptor: ManaCapabilityDescriptor
}

data class ManaCapabilityCatalogSnapshot(
    val revision: Long,
    val capabilities: List<ManaCapabilityDescriptor>
)

/**
 * Builds a stable catalogue from the actual registered Hydra tools.
 * It does not expose unregistered Android APIs or infer permissions from device model names.
 */
class ManaCapabilityCatalog(private val hydra: ManaHydraRegistry) {
    @Synchronized
    fun snapshot(revision: Long = 1L): ManaCapabilityCatalogSnapshot {
        require(revision >= 1L)
        val descriptions = hydra.describedCapabilities()
        return ManaCapabilityCatalogSnapshot(
            revision = revision,
            capabilities = descriptions.sortedBy { it.id }
        )
    }
}

/** Internal registry projection; only registered tools can appear in the catalogue. */
fun ManaHydraRegistry.describedCapabilities(): List<ManaCapabilityDescriptor> =
    registeredToolDescriptors()
