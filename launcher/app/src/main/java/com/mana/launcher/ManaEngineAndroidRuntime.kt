package com.mana.launcher

import android.content.Context
import android.content.Intent
import android.os.Build
import com.mana.os.core.EncryptedFileMicroworldStore
import com.mana.os.core.ManaEngineHealth
import com.mana.os.core.ManaEngineRequest
import com.mana.os.core.ManaEngineRuntime
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.ManaMicroworldService
import com.mana.os.core.ManaReasoningPort
import com.mana.os.core.ManaReasoningRequest
import com.mana.os.core.ManaReasoningResult
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.SecurityCapability
import com.mana.os.core.SecurityGrant
import com.mana.os.core.SecurityAction
import com.mana.os.core.ManaHydraTool
import com.mana.os.core.ManaShogun
import com.mana.os.core.ManaSystemCore
import com.mana.os.core.ManaSystemContext
import com.mana.os.core.ManaSystemModule
import com.mana.os.core.ShogunPlanReport
import com.mana.os.core.ShogunApprovalRequest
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
    diary: ManaDiaryService,
    lifeManager: ManaLifeManagerService,
    keyProvider: ManaAndroidKeyProvider
) : AutoCloseable {
    private val appContext = context.applicationContext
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
    private val runtime: ManaEngineRuntime

    init {
        // Built-in public diagnostics are explicitly granted read-only access.
        // Personal memory is exposed only through a bounded, read-only tool after explicit plan approval; no network, file writes, or system mutation is exposed.
        security.grant(SecurityGrant(SecurityCapability("owner", "system.status", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "device.capabilities", SecurityAction.READ)))
        // Personal memory remains read-only and can only be accessed through a reviewed Shogun plan.
        security.grant(SecurityGrant(SecurityCapability("owner", "memory.read", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "diary.read", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "life.tasks.read", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "life.tasks.write", SecurityAction.WRITE)))
        security.grant(SecurityGrant(SecurityCapability("owner", "modules.read", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "modules.status", SecurityAction.READ)))
        security.grant(SecurityGrant(SecurityCapability("owner", "modules.open", SecurityAction.EXECUTE)))
        security.grant(SecurityGrant(SecurityCapability("owner", "model.infer", SecurityAction.EXECUTE)))
        hydra.register(ManaMemorySearchHydraTool(memory))
        hydra.register(ManaDiarySearchHydraTool(diary))
        hydra.register(ManaLifeTaskSearchHydraTool(lifeManager))
        hydra.register(ManaLifeTaskCompleteHydraTool(lifeManager))
        hydra.register(ManaLifeTaskCreateHydraTool(lifeManager))
        hydra.register(ManaLifeTaskUpdateHydraTool(lifeManager))
        hydra.register(ManaModuleCatalogHydraTool())
        hydra.register(ManaModuleStatusHydraTool(::moduleRuntimeStatus))
        hydra.register(ManaLocalInferenceHydraTool(infer = { prompt ->
            brain.probePrimaryQwen3Model(prompt) to true
        }))
        hydra.register(ManaModuleOpenHydraTool(::openMANAFeatureScreen))
        hydra.register(object : ManaHydraTool {
            override val id = "system.status"
            override val capability = SecurityCapability("owner", "system.status", SecurityAction.READ)
            override val parallelSafe = true
            override fun execute(input: String): String {
                require(input.isBlank()) { "system.status does not accept arguments" }
                return "phase=${system.phase}; device=${Build.DEVICE}; api=${Build.VERSION.SDK_INT}; microworld=${microworld.snapshot().runState}; revision=${microworld.snapshot().revision}"
            }
        })
        hydra.register(object : ManaHydraTool {
            override val id = "device.capabilities"
            override val capability = SecurityCapability("owner", "device.capabilities", SecurityAction.READ)
            override val parallelSafe = true
            override fun execute(input: String): String {
                require(input.isBlank()) { "device.capabilities does not accept arguments" }
                return "api=${Build.VERSION.SDK_INT}; product=${Build.PRODUCT}; abis=${Build.SUPPORTED_ABIS.joinToString(",")}; processors=${Runtime.getRuntime().availableProcessors()}"
            }
        })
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
            override val id = "engine.life-manager"
            override val dependencies = setOf("engine.memory")
            override fun start(context: ManaSystemContext) { context.services["lifeManager"] = lifeManager }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.brain"
            override fun start(context: ManaSystemContext) { context.services["reasoning"] = reasoning }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.shogun"
            override val dependencies = setOf("engine.brain", "engine.memory", "engine.microworld", "engine.life-manager")
            override fun start(context: ManaSystemContext) {
                context.services["shogun"] = shogun
                context.services["hydra"] = hydra
            }
        })
        runtime = ManaEngineRuntime(
            system, reasoning, memory, microworld, shogun,
            resourceSnapshots = ManaAndroidResourceSnapshotProvider(appContext)
        )
    }

    /** Constant-time lifecycle probe used by the Android UI; does not inspect encrypted memory. */
    fun isReady(): Boolean = runtime.isReady()

    /** Constant-time Engine state snapshot for Binder/UI callers. */
    fun statusSnapshot(): Pair<com.mana.os.core.ManaEngineState, String?> = runtime.statusSnapshot()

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

    /** Brain prepares a typed plan; no Hydra tool executes before explicit owner confirmation. */
    suspend fun prepareBrainPlannedTask(
        objective: String,
        principal: String = "owner"
    ): ShogunApprovalRequest {
        require(objective.isNotBlank() && objective.length <= 4_000)
        val registered = hydra.registeredTools()
        check(registered.isNotEmpty()) { "В Hydra пока нет зарегистрированных инструментов для планирования." }
        val catalog = registered.map { id ->
            val description = when (id) {
                "system.status" -> "Read-only current MANA Engine phase and Microworld status; input must be empty"
                "device.capabilities" -> "Read-only Android API, product, ABI and processor information; input must be empty"
                "memory.search" -> "Read-only search of the owner local encrypted memory; PERSONAL data; input is a short search query"
                "diary.search" -> "Read-only search of the owner encrypted diary; PERSONAL data; input is a short search query"
                "life.tasks.search" -> "Read-only search of pending owner Life Manager tasks; PERSONAL data; input is a short search query"
                "life.tasks.complete" -> "Complete exactly one existing Life Manager task by taskId; PERSONAL data; mutating WRITE action requiring one-time owner approval"
                "life.tasks.create" -> "Create exactly one Life Manager task with title and optional ISO-8601 dueAt; PERSONAL data; mutating WRITE action requiring one-time owner approval"
                "life.tasks.update" -> "Edit exactly one pending Life Manager task by taskId; only title and/or dueAt may change; exact JSON diff is shown in owner-reviewed plan; PERSONAL data; mutating WRITE action requiring one-time owner approval"
                "modules.catalog" -> "Read-only catalogue of MANA app screens, entry points and known limitations; input must be empty"
                "modules.status" -> "Read-only live snapshot of observed Engine state, model metadata, bundled voice/avatar assets and Android permission grants; inference evidence is scoped to the current process; input must be empty"
                "model.infer" -> "Run one real Qwen3 1.7B GGUF inference probe through the bundled llama.cpp provider; no cloud fallback; max 4000 prompt chars and 6000 output chars; resource-intensive EXECUTE requiring one-time owner approval"
                "modules.open" -> "Open one allowlisted MANA screen by exact module id; no arbitrary component or intent; requires one-time owner approval"
                else -> "Registered MANA capability: $id"
            }
            ShogunToolDescriptor(id, description)
        }
        val decomposer = ManaBrainShogunDecomposer(ManaBrainBridgePlanInference(brain), catalog, principal)
        return runtime.prepareDecomposedTask(objective, decomposer)
    }

    /** Consumes a one-time, expiring owner approval before any planned tool is invoked. */
    suspend fun approveAndExecuteBrainPlannedTask(
        approvalId: String,
        ownerConfirmed: Boolean
    ): ShogunPlanReport {
        return runtime.approveAndExecutePlan(approvalId, ownerConfirmed)
    }

    /**
     * Reports only facts observable from this app process. A configured GGUF is not
     * reported as inference-ready until a real generation probe succeeds.
     */
    private fun moduleRuntimeStatus(): String {
        val health = runtime.health()
        val model = runCatching { ManaGgufModelStore(appContext).activeModel() }.getOrNull()
        fun permission(name: String): String = when {
            name == android.Manifest.permission.BLUETOOTH_CONNECT &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> "NOT_REQUIRED"
            name == android.Manifest.permission.POST_NOTIFICATIONS &&
                Build.VERSION.SDK_INT < 33 -> "NOT_REQUIRED"
            appContext.checkSelfPermission(name) == android.content.pm.PackageManager.PERMISSION_GRANTED -> "GRANTED"
            else -> "NOT_GRANTED"
        }
        val voiceAsset = runCatching {
            appContext.assets.open("mana_voice/ru_RU-irina-medium.onnx").use { true }
        }.getOrDefault(false)
        val avatarAsset = runCatching {
            appContext.assets.open("mana_avatar_genesis.gltf").use { true }
        }.getOrDefault(false)
        return listOf(
            "engine.state=${health.state}",
            "engine.system_phase=${health.systemPhase}",
            "engine.memory_items=${health.activeMemoryItems}",
            "engine.microworld_revision=${health.microworldRevision}",
            "engine.last_failure=${health.lastFailure?.take(240) ?: "none"}",
            "model.qwen3_configured=${model?.modelId == ManaGgufModelStore.QWEN3_MODEL_ID}",
            "model.gguf_configured=${model != null}",
            "model.gguf_bytes=${model?.bytes ?: 0L}",
            "model.inference=${ManaLocalInferenceProbeState.current()}",
            "voice.piper_asset=${if (voiceAsset) "PRESENT" else "MISSING"}",
            "avatar.gltf_asset=${if (avatarAsset) "PRESENT" else "MISSING"}",
            "permission.record_audio=${permission(android.Manifest.permission.RECORD_AUDIO)}",
            "permission.read_contacts=${permission(android.Manifest.permission.READ_CONTACTS)}",
            "permission.bluetooth_connect=${permission(android.Manifest.permission.BLUETOOTH_CONNECT)}",
            "android.api=${Build.VERSION.SDK_INT}",
            "android.primary_abi=${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"}"
        ).joinToString("\n")
    }

    /** Opens only an allowlisted first-party MANA screen; no generic intent/component input. */
    private fun openMANAFeatureScreen(moduleId: String) {
        val intent = when (moduleId) {
            "main" -> Intent(appContext, MainActivity::class.java)
            "avatar" -> Intent(appContext, ManaAvatarPreviewActivity::class.java)
            "diagnostics" -> Intent(appContext, ManaDiagnosticsActivity::class.java)
            "system_status" -> Intent(appContext, ManaSystemStatusActivity::class.java)
            "recovery" -> Intent(appContext, ManaRecoveryHubActivity::class.java)
            "shield" -> Intent(appContext, ManaShieldActivity::class.java)
            "updates" -> Intent(appContext, ManaAppUpdateActivity::class.java)
            "games" -> Intent(appContext, ManaGameIntelligenceActivity::class.java)
            "minecraft" -> Intent(appContext, ManaMinecraftCompanionActivity::class.java)
            "vehicle" -> Intent(appContext, ManaVehicleDiagnosticsActivity::class.java)
            "devices" -> Intent(appContext, ManaDevicesActivity::class.java)
            "integrations" -> Intent(appContext, ManaIntegrationSettingsActivity::class.java)
            "engineering" -> Intent(appContext, ManaEngineeringActivity::class.java)
            "documents" -> Intent(appContext, ManaDocumentStorageActivity::class.java)
            "future_updates" -> Intent(appContext, ManaFutureUpdatesActivity::class.java)
            "adaptive_learning" -> Intent(appContext, ManaAdaptiveLearningActivity::class.java)
            "wallpaper" -> Intent(appContext, ManaWallpaperStudioActivity::class.java)
            "control_center" -> Intent(appContext, ManaControlCenterActivity::class.java)
            else -> throw IllegalArgumentException("Unknown MANA module id.")
        }
        appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Exposes only the bounded worker-count decision for the status UI. */
    fun currentParallelismDecision(): com.mana.os.core.ManaParallelismDecision =
        runtime.currentParallelismDecision()

    fun health(): ManaEngineHealth = runtime.health()

    override fun close() {
        runtime.stop()
    }
}
