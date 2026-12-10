package com.mana.launcher

import android.content.Context
import android.os.Build
import com.mana.os.core.EncryptedFileMicroworldStore
import com.mana.os.core.ManaEngineHealth
import com.mana.os.core.ManaEngineRequest
import com.mana.os.core.ManaInferenceDemand
import com.mana.os.core.ManaInferenceBudget
import com.mana.os.core.ManaResourceSnapshot
import com.mana.os.core.ManaEngineResourceGovernor
import com.mana.os.core.ManaEngineRuntime
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaMicroworldService
import com.mana.os.core.ManaReasoningPort
import com.mana.os.core.ManaReasoningRequest
import com.mana.os.core.ManaReasoningResult
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.ManaShogun
import com.mana.os.core.ManaSystemCore
import com.mana.os.core.ManaSystemContext
import com.mana.os.core.ManaSystemModule
import com.mana.os.core.DeviceFacts
import java.io.File

/**
 * Android composition root for the shared MANA Engine runtime.
 * This is an application-process integration prototype, not a privileged OS daemon.
 */
class ManaEngineAndroidRuntime(
    context: Context,
    private val brain: ManaBrainBridge,
    memory: ManaMemoryService,
    keyProvider: ManaAndroidKeyProvider
) : AutoCloseable {
    private val appContext = context.applicationContext
    private companion object {
        const val INTERNAL_ENGINE_PRINCIPAL = "mana.engine"
    }

    private val microworld = run {
        val worldFile = File(appContext.filesDir, "mana/microworld.bin")
        try {
            ManaMicroworldService(
                EncryptedFileMicroworldStore(
                    worldFile,
                    keyProvider,
                    "mana.microworld.v1"
                )
            )
        } catch (error: Exception) {
            val recoveryCopy = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    worldFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "microworld"
                )
            }.getOrNull()
            val detail = recoveryCopy?.name ?: "recovery-copy-unavailable"
            throw IllegalStateException(
                "MANA Microworld could not be opened. Original data was not modified; recovery: $detail",
                error
            )
        }
    }
    private val security = ManaSecurityService()
    private val hydra = ManaHydraRegistry(security)
    private val shogun = ManaShogun(hydra)
    private val reasoning = ManaReasoningPort { request ->
        val result = brain.respondDetailed(
            prompt = request.prompt,
            allowCloud = request.allowCloud,
            sensitive = request.sensitive,
            preferredCloudProvider = request.preferredCloudProvider
        )
        ManaReasoningResult(result.text, result.provider, result.local)
    }
    private val system = ManaSystemCore(
        DeviceFacts(
            product = Build.PRODUCT.ifBlank { "android-product" },
            device = Build.DEVICE.ifBlank { "android-device" },
            androidApi = Build.VERSION.SDK_INT,
            kernelRelease = System.getProperty("os.version") ?: "unknown",
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        )
    )
    private val resourceGovernor = ManaEngineResourceGovernor(ManaAndroidResourceSnapshotProvider(appContext))
    private val runtime: ManaEngineRuntime

    init {
        system.register(object : ManaSystemModule {
            override val id = "engine.memory"
            override fun start(context: ManaSystemContext) { context.services["memory"] = memory }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.microworld"
            override val dependencies = setOf("engine.memory")
            override fun start(context: ManaSystemContext) { context.services["microworld"] = microworld }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.brain"
            override fun start(context: ManaSystemContext) { context.services["reasoning"] = reasoning }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.shogun"
            override val dependencies = setOf("engine.brain", "engine.memory", "engine.microworld")
            override fun start(context: ManaSystemContext) {
                context.services["shogun"] = shogun
                context.services["hydra"] = hydra
            }
        })
        runtime = ManaEngineRuntime(
            system = system,
            reasoning = reasoning,
            memory = memory,
            microworld = microworld,
            shogun = shogun,
            resourceGovernor = resourceGovernor
        )

        // MANA ships a small, model-independent read-only capability baseline.
        // Feature modules can add their own typed tools through registerCapability().
        registerCapability(
            object : com.mana.os.core.ManaDescribedHydraTool {
                override val id = "engine.health"
                override val capability = com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = id,
                    action = com.mana.os.core.SecurityAction.READ
                )
                override val descriptor = com.mana.os.core.ManaCapabilityDescriptor(
                    id = id,
                    domain = com.mana.os.core.ManaCapabilityDomain.DEVICE,
                    summary = "Read MANA Engine state, supervisor phase, memory count and latest failure.",
                    risk = com.mana.os.core.ManaCapabilityRisk.READ_ONLY
                )
                override fun execute(input: String): String {
                    require(input.isBlank()) { "engine.health accepts no input." }
                    val health = runtime.health()
                    return listOf(
                        "engine_state=${health.state.name}",
                        "system_phase=${health.systemPhase.name}",
                        "microworld_revision=${health.microworldRevision}",
                        "active_memory_items=${health.activeMemoryItems}",
                        "last_failure=${health.lastFailure ?: "none"}"
                    ).joinToString("\n")
                }
            },
            com.mana.os.core.SecurityGrant(
                com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = "engine.health",
                    action = com.mana.os.core.SecurityAction.READ
                )
            )
        )
        registerCapability(
            object : com.mana.os.core.ManaDescribedHydraTool {
                override val id = "memory.recall"
                override val capability = com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = id,
                    action = com.mana.os.core.SecurityAction.READ
                )
                override val descriptor = com.mana.os.core.ManaCapabilityDescriptor(
                    id = id,
                    domain = com.mana.os.core.ManaCapabilityDomain.DEVICE,
                    summary = "Retrieve up to ten non-sensitive matching entries from encrypted local memory.",
                    risk = com.mana.os.core.ManaCapabilityRisk.READ_ONLY,
                    offlineAvailable = true
                )
                override fun execute(input: String): String {
                    require(input.length <= 256) { "memory.recall query is too long." }
                    val items = memory.recall(input)
                        .filter { it.sensitivity == com.mana.os.core.DataSensitivity.PUBLIC ||
                            it.sensitivity == com.mana.os.core.DataSensitivity.PERSONAL }
                        .take(10)
                    var remaining = 8_000
                    return items.mapNotNull { item ->
                        val entry = "[${item.category}] ${item.content}".take(remaining)
                        if (entry.isBlank()) null else {
                            remaining -= entry.length
                            entry.takeIf { remaining >= 0 }
                        }
                    }.joinToString("\n")
                }
            },
            com.mana.os.core.SecurityGrant(
                com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = "memory.recall",
                    action = com.mana.os.core.SecurityAction.READ
                )
            )
        )
        registerCapability(
            object : com.mana.os.core.ManaDescribedHydraTool {
                override val id = "system.device_facts"
                override val capability = com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = id,
                    action = com.mana.os.core.SecurityAction.READ
                )
                override val descriptor = com.mana.os.core.ManaCapabilityDescriptor(
                    id = id,
                    domain = com.mana.os.core.ManaCapabilityDomain.DEVICE,
                    summary = "Read non-secret Android build and device facts.",
                    risk = com.mana.os.core.ManaCapabilityRisk.READ_ONLY
                )
                override fun execute(input: String): String {
                    require(input.isBlank()) { "system.device_facts accepts no input." }
                    return listOf(
                        "product=${Build.PRODUCT}",
                        "device=${Build.DEVICE}",
                        "manufacturer=${Build.MANUFACTURER}",
                        "model=${Build.MODEL}",
                        "android_api=${Build.VERSION.SDK_INT}",
                        "abi=${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}",
                        "kernel=${System.getProperty("os.version") ?: "unknown"}"
                    ).joinToString("\n")
                }
            },
            com.mana.os.core.SecurityGrant(
                com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = "system.device_facts",
                    action = com.mana.os.core.SecurityAction.READ
                )
            )
        )
        registerCapability(
            object : com.mana.os.core.ManaDescribedHydraTool {
                override val id = "system.resource_snapshot"
                override val capability = com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = id,
                    action = com.mana.os.core.SecurityAction.READ
                )
                override val descriptor = com.mana.os.core.ManaCapabilityDescriptor(
                    id = id,
                    domain = com.mana.os.core.ManaCapabilityDomain.DEVICE,
                    summary = "Read current memory, CPU, battery, thermal and accelerator telemetry.",
                    risk = com.mana.os.core.ManaCapabilityRisk.READ_ONLY
                )
                override fun execute(input: String): String {
                    require(input.isBlank()) { "system.resource_snapshot accepts no input." }
                    val snapshot = resourceGovernor.snapshot()
                    return listOf(
                        "total_memory_bytes=${snapshot.totalMemoryBytes}",
                        "available_memory_bytes=${snapshot.availableMemoryBytes}",
                        "cpu_cores=${snapshot.cpuCoreCount}",
                        "battery_percent=${snapshot.batteryPercent}",
                        "charging=${snapshot.isCharging}",
                        "thermal_severity=${snapshot.thermalSeverity.name}",
                        "accelerators=${snapshot.supportedAccelerators.sorted().joinToString(",")}"
                    ).joinToString("\n")
                }
            },
            com.mana.os.core.SecurityGrant(
                com.mana.os.core.SecurityCapability(
                    principal = INTERNAL_ENGINE_PRINCIPAL,
                    resource = "system.resource_snapshot",
                    action = com.mana.os.core.SecurityAction.READ
                )
            )
        )
    }

    /**
     * Registers a host-implemented, typed MANA capability.
     *
     * Registration is deliberately separate from authorization: the host must supply
     * an explicit grant for the exact trusted principal, resource and action. The model
     * never receives Android permissions or the ability to register its own tools.
     */
    fun registerCapability(
        tool: com.mana.os.core.ManaHydraTool,
        grant: com.mana.os.core.SecurityGrant
    ) {
        require(tool.id !in hydra.registeredTools()) {
            "A Hydra capability with this ID is already registered."
        }
        require(grant.capability.principal == tool.capability.principal) {
            "Capability grant principal must match the tool's trusted principal."
        }
        require(grant.capability.resource == tool.id) {
            "Capability grant resource must match the registered tool ID."
        }
        require(grant.capability.action == tool.capability.action) {
            "Capability grant action must match the tool's declared action."
        }
        security.grant(grant)
        try {
            hydra.register(tool)
        } catch (error: Exception) {
            security.revoke(grant.capability)
            throw error
        }
    }

    /** Exposes only registered capability IDs, never raw Android permissions. */
    fun availableCapabilities(): List<String> = shogun.availableCapabilities()

    /** Descriptive metadata for the exact capabilities registered in Hydra. */
    fun capabilityCatalog(): com.mana.os.core.ManaCapabilityCatalogSnapshot =
        com.mana.os.core.ManaCapabilityCatalog(hydra).snapshot()

    /**
     * Executes a deterministic, model-independent sequence of registered MANA tools.
     * Caller identity is fixed by the trusted Engine service; unknown tools and missing
     * capability grants fail closed inside Hydra.
     */
    fun executeRegisteredTask(
        taskId: String,
        objective: String,
        actions: List<Pair<String, String>>
    ): com.mana.os.core.ShogunTaskReport {
        require(taskId.isNotBlank() && taskId.length <= 80)
        require(objective.isNotBlank() && objective.length <= 8_000)
        require(actions.isNotEmpty() && actions.size <= 64)
        require(actions.all { it.first.isNotBlank() && it.first.length <= 64 && it.second.length <= 32_000 })
        require(actions.all { (toolId, _) -> hydra.isReadOnlyCapability(toolId) }) {
            "Direct deterministic execution is restricted to registered read-only capabilities."
        }
        return shogun.execute(
            com.mana.os.core.ShogunTask(
                id = taskId,
                objective = objective,
                calls = actions.map { (toolId, input) ->
                    com.mana.os.core.ManaHydraCall(
                        toolId = toolId,
                        principal = INTERNAL_ENGINE_PRINCIPAL,
                        input = input
                    )
                }
            )
        )
    }

    /** Executes a structured goal through MANA Brain -> Shogun -> Hydra. */
    suspend fun executeGoal(
        objective: String,
        trustedPrincipal: String,
        constraints: List<String> = emptyList(),
        sensitivity: com.mana.os.core.DataSensitivity = com.mana.os.core.DataSensitivity.PERSONAL,
        approvalPort: com.mana.os.core.ManaActionApprovalPort =
            com.mana.os.core.ManaDenyAllActionApprovals
    ): com.mana.os.core.ManaExecutionReport {
        require(trustedPrincipal.isNotBlank()) { "A trusted host principal is required." }
        val request = com.mana.os.core.ManaTaskPlanningRequest(
            id = "goal-" + java.util.UUID.randomUUID().toString(),
            objective = objective,
            principal = trustedPrincipal,
            constraints = constraints,
            sensitivity = sensitivity
        )
        return runtime.executeGoal(request, approvalPort)
    }

    fun start(): ManaEngineHealth {
        val health = runtime.start()
        // The encrypted backlog is advisory and must never prevent Brain startup.
        runCatching { ManaGenesisFirstBootService(appContext).refresh() }
            .onFailure { android.util.Log.e("MANA", "First-boot backlog checkpoint failed", it) }
        runCatching { ManaGenesisWorkScheduler.ensureScheduled(appContext) }
            .onFailure { android.util.Log.e("MANA", "Periodic inventory scheduling failed", it) }
        return health
    }

    suspend fun think(
        text: String,
        allowCloud: Boolean = false,
        sensitive: Boolean = false,
        preferredCloudProvider: String? = null,
        includePersonalMemory: Boolean = true,
        memoryQuery: String = text,
        allowPersonalMemoryToCloud: Boolean = false
    ) = runtime.think(
        ManaEngineRequest(
            text = text,
            allowCloud = allowCloud,
            sensitive = sensitive,
            preferredCloudProvider = preferredCloudProvider,
            includePersonalMemory = includePersonalMemory,
            memoryQuery = memoryQuery,
            allowPersonalMemoryToCloud = allowPersonalMemoryToCloud
        )
    )

    fun health(): ManaEngineHealth = runtime.health()

    fun evaluateResources(demand: ManaInferenceDemand): ManaInferenceBudget =
        runtime.evaluateResources(demand)

    fun readResourceSnapshot(): ManaResourceSnapshot = runtime.readResourceSnapshot()

    override fun close() {
        runtime.stop()
    }
}
