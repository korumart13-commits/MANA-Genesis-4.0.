package com.mana.os.core

import java.time.Instant

enum class GenesisWorkStatus {
    IMPLEMENTED, SOURCE_TESTED, INTEGRATION_PENDING, DEVICE_VALIDATION_PENDING, BLOCKED
}

enum class GenesisWorkPriority { CRITICAL, HIGH, NORMAL, LOW }

data class GenesisWorkItem(
    val id: String,
    val title: String,
    val description: String,
    val priority: GenesisWorkPriority,
    val status: GenesisWorkStatus,
    val dependencies: Set<String> = emptySet(),
    val requiredEvidence: Set<String> = emptySet(),
    val ownerApprovalRequired: Boolean = false
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}")))
        require(title.isNotBlank() && description.isNotBlank())
    }
}

data class GenesisCapabilitySnapshot(
    val deviceFingerprint: String,
    val androidApi: Int,
    val installedModules: Set<String>,
    val availableCapabilities: Set<String>,
    val observedAt: Instant = Instant.now()
) {
    init {
        require(deviceFingerprint.isNotBlank())
        require(androidApi > 0)
    }
}

data class GenesisDevelopmentPlan(
    val snapshot: GenesisCapabilitySnapshot,
    val orderedWork: List<GenesisWorkItem>,
    val blockedWork: List<GenesisWorkItem>,
    val generatedAt: Instant = Instant.now()
)

/**
 * Durable-plan domain model for first-boot self-completion.
 *
 * The Android host persists snapshots and work items in the encrypted MANA workspace.
 * This planner never assumes missing hardware support, grants permissions, runs generated
 * code or installs system images.
 */
class ManaGenesisBacklog(private val workItems: List<GenesisWorkItem>) {
    init {
        require(workItems.map { it.id }.distinct().size == workItems.size) {
            "Genesis work item identifiers must be unique."
        }
        val ids = workItems.map { it.id }.toSet()
        workItems.forEach { item ->
            require(item.dependencies.all { it in ids }) {
                "Unknown dependency in work item ${item.id}."
            }
        }
        validateAcyclic()
    }

    fun plan(snapshot: GenesisCapabilitySnapshot): GenesisDevelopmentPlan {
        val missing = workItems.filter { item ->
            item.status !in setOf(GenesisWorkStatus.IMPLEMENTED, GenesisWorkStatus.SOURCE_TESTED) ||
                item.requiredEvidence.any { it !in snapshot.availableCapabilities }
        }
        val missingIds = missing.map { it.id }.toSet()
        val blocked = missing.filter { item ->
            item.status == GenesisWorkStatus.BLOCKED ||
                item.dependencies.any { dependency ->
                    dependency in missingIds && workItems.single { it.id == dependency }.status == GenesisWorkStatus.BLOCKED
                }
        }
        val blockedIds = blocked.map { it.id }.toSet()
        val ordered = topologicalOrder(missing.filter { it.id !in blockedIds })
        return GenesisDevelopmentPlan(snapshot, ordered, blocked)
    }

    private fun topologicalOrder(items: List<GenesisWorkItem>): List<GenesisWorkItem> {
        val selected = items.associateBy { it.id }
        val visited = mutableSetOf<String>()
        val result = mutableListOf<GenesisWorkItem>()
        fun visit(id: String) {
            if (!visited.add(id)) return
            selected[id]?.dependencies?.filter { it in selected }?.sorted()?.forEach(::visit)
            selected[id]?.let(result::add)
        }
        items.sortedWith(compareBy<GenesisWorkItem> { it.priority.ordinal }.thenBy { it.id })
            .forEach { visit(it.id) }
        return result
    }

    private fun validateAcyclic() {
        val byId = workItems.associateBy { it.id }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(id: String) {
            if (id in visiting) error("Genesis work dependency cycle detected at $id.")
            if (!visited.add(id)) return
            visiting += id
            byId.getValue(id).dependencies.forEach(::visit)
            visiting -= id
        }
        workItems.forEach { visit(it.id) }
    }

    companion object {
        /** Initial completion backlog. Hardware-specific work remains evidence-gated. */
        /** Core-first completion backlog. The game/world renderer is intentionally deferred. */
        fun initial(): ManaGenesisBacklog = ManaGenesisBacklog(listOf(
            GenesisWorkItem("core.engine-service", "Unify MANA Engine ownership",
                "Keep one process-owned Engine, Brain, encrypted memory and module services behind lifecycle-safe Binder interfaces.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.INTEGRATION_PENDING),
            GenesisWorkItem("core.local-inference", "Complete verified local intelligence",
                "Install, hash-verify, load and run a compatible local model through MANA Brain; measure memory, latency and thermal behavior.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service"),
                requiredEvidence = setOf("verified_local_model", "local_inference_smoke")),
            GenesisWorkItem("core.encrypted-memory", "Complete persistent encrypted memory",
                "Validate memory read/write, restart persistence, backup and recovery without exposing personal data to cloud providers.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service"),
                requiredEvidence = setOf("encrypted_memory_roundtrip", "memory_restart_test")),
            GenesisWorkItem("core.personality", "Complete the single MANA personality",
                "Unify identity, stable character, self-model, continuity, reflection, preferences and experience across every MANA module.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.encrypted-memory"),
                requiredEvidence = setOf("persona_continuity_test", "identity_memory_test")),
            GenesisWorkItem("core.voice-avatar", "Complete MANA voice and 3D presence",
                "Integrate voice input/output, avatar state, expression, animation and speech synchronization under the same identity.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service", "core.personality"),
                requiredEvidence = setOf("voice_io_test", "avatar_state_sync")),
            GenesisWorkItem("core.keyboard", "Integrate MANA Voice into the single app",
                "Bundle the MANA Voice keyboard, stickers, voice input and RU/EN/JA translation into the same MANA APK; do not ship a separate keyboard app.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service"),
                requiredEvidence = setOf("ime_manifest_test", "keyboard_translation_test")),
            GenesisWorkItem("core.personal-modules", "Unify MANA personal modules",
                "Connect Diary, Memory 2, Life Studio, Connect, Life Manager, Smart Receptionist, Contact Intelligence, Yandex/VK and device modules to the same Brain and memory.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.encrypted-memory", "core.personality"),
                requiredEvidence = setOf("diary_roundtrip", "life_manager_roundtrip", "module_identity_test")),
            GenesisWorkItem("core.microworld", "Give MANA a safe native digital space",
                "Complete the local Microworld model and permission-bounded creation, observation and experiment tools. This is not the separate game/world renderer.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service", "core.local-inference", "core.personality"),
                requiredEvidence = setOf("microworld_tool_registry", "sandbox_creation_test")),
            GenesisWorkItem("core.content-policy", "Add owner-configurable content preferences",
                "Expose standard, less restrictive creative/research and strict modes while keeping mandatory legal and safety boundaries intact.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.personality"),
                requiredEvidence = setOf("owner_policy_settings_test")),
            GenesisWorkItem("core.system-ui", "Unify MANA system interface",
                "Integrate launcher, settings, control center, notifications, app access and Android permission flows as one MANA experience.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.engine-service"),
                requiredEvidence = setOf("settings_control_center_test", "notification_flow_test")),
            GenesisWorkItem("core.recovery", "Complete MANA recovery and rollback",
                "Verify encrypted backups, integrity records, recovery checkpoints, safe rollback and user-approved update staging.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.system-ui", "core.encrypted-memory"),
                requiredEvidence = setOf("verified_backup_restore", "rollback_test")),
            GenesisWorkItem("core.device-validation", "Validate the integrated MANA app on RMX5566RU",
                "Measure actual local inference, memory, voice, avatar, keyboard, modules, battery and thermal behavior on the owner's Android 16 phone.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.DEVICE_VALIDATION_PENDING,
                dependencies = setOf("core.local-inference", "core.voice-avatar", "core.keyboard",
                    "core.personal-modules", "core.microworld", "core.content-policy", "core.recovery"),
                requiredEvidence = setOf("rmx5566_physical_test")),
            GenesisWorkItem("android.permission-onboarding", "Finish permission onboarding",
                "Explain and request Android runtime permissions only when each user-enabled feature needs them.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING),
            GenesisWorkItem("android.platform-integration", "Integrate MANA into Android 16 platform",
                "Unify the Gradle app, platform Binder service, Soong product and SELinux policy in a reproducible Android 16 checkout.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("android.permission-onboarding", "core.personal-modules",
                    "core.system-ui", "core.recovery"),
                requiredEvidence = setOf("android16_aosp_checkout", "selinux_policy_tests")),
            GenesisWorkItem("android.emulator-validation", "Validate MANA platform in Android emulator",
                "Build a generic AOSP emulator target and exercise boot, package installation, Binder authorization, Brain callbacks, service reconnect, permission and update rollback flows. Emulator results do not prove RMX5566 hardware compatibility.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("android.platform-integration"),
                requiredEvidence = setOf("android_emulator_image", "binder_emulator_tests")),
            GenesisWorkItem("forge.patch-pipeline", "Complete permission-bounded self-development",
                "Connect MANA-generated diffs to isolated CI, tests, artifact provenance, backup and signed update staging. Local-first operation must not require a cloud API key.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("core.local-inference", "core.encrypted-memory",
                    "core.personality", "android.emulator-validation"),
                requiredEvidence = setOf("isolated_ci", "artifact_signing")),
            GenesisWorkItem("brain.gpt-link", "Add optional GPT engineering connector",
                "Allow owner-configured OpenAI engineering sessions and review only after explicit per-session cloud consent; this is optional and not a prerequisite for local MANA.",
                GenesisWorkPriority.NORMAL, GenesisWorkStatus.INTEGRATION_PENDING,
                requiredEvidence = setOf("owner_openai_api_key", "cloud_consent")),
            GenesisWorkItem("security.lab", "Build defensive security research lab",
                "Add quarantined static analysis, harmless behavior simulation, detection-rule tests and remediation workflow.",
                GenesisWorkPriority.NORMAL, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("forge.patch-pipeline")),
            GenesisWorkItem("device.public-source-discovery", "Search public device and kernel source candidates",
                "Search public repository metadata for RMX5566RU, RE645F and SM6225/bengal; preserve provenance and classify all hits as unverified until exact build compatibility is demonstrated.",
                GenesisWorkPriority.NORMAL, GenesisWorkStatus.INTEGRATION_PENDING),
            GenesisWorkItem("device.rmx5566.sources", "Verify exact RMX5566 hardware sources",
                "Obtain matching OEM kernel, device tree, vendor interfaces, partition metadata and restore package.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.BLOCKED,
                dependencies = setOf("device.public-source-discovery"),
                requiredEvidence = setOf("verified_rmx5566_kernel", "verified_device_tree", "verified_vendor", "stock_restore")),
            GenesisWorkItem("device.rom-build", "Build and validate RMX5566 system image",
                "Build only after exact sources and restore path are verified; test boot, AVB, SELinux, hardware and rollback.",
                GenesisWorkPriority.CRITICAL, GenesisWorkStatus.BLOCKED,
                dependencies = setOf("android.platform-integration", "android.emulator-validation", "device.rmx5566.sources"),
                requiredEvidence = setOf("aosp_product_build", "avb_verified", "device_boot_test", "rollback_test"),
                ownerApprovalRequired = true),
            GenesisWorkItem("device.first-boot-self-completion", "Run first-boot MANA completion",
                "Inventory installed capabilities, persist missing work, research compatible modules, request GPT review when configured, test changes and stage safe updates.",
                GenesisWorkPriority.HIGH, GenesisWorkStatus.INTEGRATION_PENDING,
                dependencies = setOf("forge.patch-pipeline", "android.platform-integration", "device.public-source-discovery"))
        ))    }
}
