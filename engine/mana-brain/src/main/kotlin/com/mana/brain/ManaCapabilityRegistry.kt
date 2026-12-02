package com.mana.brain

/**
 * Project-owned capability contract for Shogun/Hydra.
 *
 * The registry never grants Android permissions. A platform adapter reports what the
 * owner has actually enabled; execution is possible only for a registered capability.
 */
enum class ManaAccessMechanism {
    ANDROID_PUBLIC_API,
    RUNTIME_PERMISSION,
    SPECIAL_APP_ACCESS,
    SYSTEM_ROLE,
    ACCESSIBILITY_SERVICE,
    ADB_DEBUG_SESSION,
    DEVICE_OWNER,
    PLATFORM_SIGNED_SERVICE
}

enum class ManaCapabilityRisk {
    READ_ONLY,
    LOCAL_CHANGE,
    EXTERNAL_SIDE_EFFECT,
    IRREVERSIBLE
}

enum class ManaCapabilityAvailability {
    AVAILABLE,
    PERMISSION_REQUIRED,
    OWNER_CONFIRMATION_REQUIRED,
    UNSUPPORTED,
    BLOCKED
}

data class ManaCapabilityDescriptor(
    val id: String,
    val title: String,
    val mechanism: ManaAccessMechanism,
    val requiredGrants: Set<String> = emptySet(),
    val risk: ManaCapabilityRisk = ManaCapabilityRisk.READ_ONLY,
    val requiresOwnerConfirmation: Boolean = risk == ManaCapabilityRisk.EXTERNAL_SIDE_EFFECT ||
        risk == ManaCapabilityRisk.IRREVERSIBLE
) {
    init {
        require(ID_PATTERN.matches(id)) { "Capability id must be a stable lowercase identifier." }
        require(title.isNotBlank()) { "Capability title must not be blank." }
        require(requiredGrants.none { it.isBlank() }) { "Grant identifiers must not be blank." }
    }

    companion object {
        private val ID_PATTERN = Regex("[a-z][a-z0-9]*(\\.[a-z][a-z0-9_-]*)+")
    }
}

data class ManaCapabilityStatus(
    val descriptor: ManaCapabilityDescriptor,
    val availability: ManaCapabilityAvailability,
    val missingGrants: Set<String> = emptySet(),
    val detail: String? = null
)

interface ManaCapabilityExecutor {
    val descriptor: ManaCapabilityDescriptor
    suspend fun execute(input: String): String
}

/** Status-only entry: reports Android access but does not implement the product action. */
class ManaCapabilityProbe(
    override val descriptor: ManaCapabilityDescriptor
) : ManaCapabilityExecutor {
    override suspend fun execute(input: String): String {
        require(input.isBlank()) { "Capability access probes do not accept commands." }
        throw UnsupportedOperationException(
            "This entry reports access state only; no action handler is implemented."
        )
    }
}

/**
 * Implemented by the Android layer using PackageManager, RoleManager, AppOps,
 * AccessibilityManager and explicitly configured ADB/Device Owner state.
 * It must report observed state; it must never simulate a grant.
 */
interface ManaCapabilityAccess {
    fun isSupported(descriptor: ManaCapabilityDescriptor): Boolean
    fun missingGrants(descriptor: ManaCapabilityDescriptor): Set<String>
    fun hasOwnerConfirmation(capabilityId: String): Boolean
}

class ManaCapabilityDeniedException(
    val capabilityId: String,
    val availability: ManaCapabilityAvailability,
    message: String
) : SecurityException(message)

/**
 * Deterministic capability registry. There is deliberately no arbitrary shell,
 * reflection, root, or "run command" capability in this API.
 */
class ManaCapabilityRegistry(
    private val access: ManaCapabilityAccess,
    private val maxInputChars: Int = DEFAULT_MAX_INPUT_CHARS
) {
    private val executors = LinkedHashMap<String, ManaCapabilityExecutor>()

    init {
        require(maxInputChars > 0) { "Maximum capability input length must be positive." }
    }

    @Synchronized
    fun register(executor: ManaCapabilityExecutor) {
        val id = executor.descriptor.id
        require(id !in executors) { "Capability '$id' is already registered." }
        executors[id] = executor
    }

    @Synchronized
    fun status(id: String): ManaCapabilityStatus {
        val executor = executors[id]
            ?: return ManaCapabilityStatus(
                descriptor = unknownDescriptor(id),
                availability = ManaCapabilityAvailability.BLOCKED,
                detail = "Capability is not registered."
            )
        return evaluate(executor.descriptor)
    }

    @Synchronized
    fun snapshot(): List<ManaCapabilityStatus> =
        executors.values.map { evaluate(it.descriptor) }

    suspend fun execute(id: String, input: String): String {
        require(input.length <= maxInputChars) { "Capability input exceeds the configured limit." }
        val executor = synchronized(this) { executors[id] }
            ?: throw ManaCapabilityDeniedException(
                id,
                ManaCapabilityAvailability.BLOCKED,
                "Capability '$id' is not registered."
            )
        val current = evaluate(executor.descriptor)
        if (current.availability != ManaCapabilityAvailability.AVAILABLE) {
            throw ManaCapabilityDeniedException(
                id,
                current.availability,
                current.detail ?: "Capability '$id' is not currently available."
            )
        }
        // Re-check immediately before dispatch; permission/consent may have changed.
        if (executor.descriptor.requiresOwnerConfirmation &&
            !access.hasOwnerConfirmation(id)
        ) {
            throw ManaCapabilityDeniedException(
                id,
                ManaCapabilityAvailability.OWNER_CONFIRMATION_REQUIRED,
                "Owner confirmation is required for '$id'."
            )
        }
        return executor.execute(input)
    }

    private fun evaluate(descriptor: ManaCapabilityDescriptor): ManaCapabilityStatus {
        if (!access.isSupported(descriptor)) {
            return ManaCapabilityStatus(
                descriptor,
                ManaCapabilityAvailability.UNSUPPORTED,
                detail = "This Android build or device does not expose the required mechanism."
            )
        }
        val missing = access.missingGrants(descriptor)
        if (missing.isNotEmpty()) {
            return ManaCapabilityStatus(
                descriptor,
                ManaCapabilityAvailability.PERMISSION_REQUIRED,
                missing,
                "Owner action is required in Android settings."
            )
        }
        if (descriptor.requiresOwnerConfirmation &&
            !access.hasOwnerConfirmation(descriptor.id)
        ) {
            return ManaCapabilityStatus(
                descriptor,
                ManaCapabilityAvailability.OWNER_CONFIRMATION_REQUIRED,
                detail = "The capability is available, but this operation needs owner confirmation."
            )
        }
        return ManaCapabilityStatus(descriptor, ManaCapabilityAvailability.AVAILABLE)
    }

    private fun unknownDescriptor(id: String) = ManaCapabilityDescriptor(
        id = if (Regex("[a-z][a-z0-9]*(\\.[a-z][a-z0-9_-]*)+").matches(id)) id else "mana.unknown",
        title = "Unknown capability",
        mechanism = ManaAccessMechanism.ANDROID_PUBLIC_API
    )

    companion object {
        const val DEFAULT_MAX_INPUT_CHARS = 32_768
    }
}
