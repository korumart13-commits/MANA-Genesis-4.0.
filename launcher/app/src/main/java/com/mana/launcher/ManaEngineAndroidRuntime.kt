package com.mana.launcher

import android.content.Context
import android.os.Build
import com.mana.os.core.EncryptedFileMicroworldStore
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.os.core.ManaEngineHealth
import com.mana.os.core.ManaEngineRequest
import com.mana.os.core.ManaEngineRuntime
import com.mana.os.core.ManaHydraCall
import com.mana.os.core.ManaHydraRegistry
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.EncryptedFileManaLifeTaskStore
import com.mana.os.core.ManaSmartReceptionistPolicy
import com.mana.os.core.ManaReceptionistSettings
import com.mana.os.core.ManaMicroworldService
import com.mana.os.core.ManaReasoningPort
import com.mana.os.core.ManaReasoningRequest
import com.mana.os.core.ManaReasoningResult
import com.mana.os.core.DataSensitivity
import com.mana.os.core.ShogunTask
import com.mana.os.core.ManaSecurityService
import com.mana.os.core.EncryptedFileManaSecurityStore
import com.mana.os.core.ManaSkillEvolutionEngine
import com.mana.os.core.ShogunTaskReport
import com.mana.os.core.EncryptedFileManaSkillStore
import com.mana.os.core.InMemoryManaSkillStore
import com.mana.os.core.EncryptedFileManaPersonalityStore
import com.mana.os.core.InMemoryManaPersonalityStore
import com.mana.os.core.ManaPersonalityService
import com.mana.os.core.ManaShogun
import com.mana.os.core.ManaSystemCore
import com.mana.os.core.ManaSystemContext
import com.mana.os.core.ManaSystemModule
import com.mana.os.core.DeviceFacts
import java.io.File
import java.time.Duration

/**
 * Android composition root for the shared MANA Engine runtime.
 * This is an application-process integration prototype, not a privileged OS daemon.
 */
class ManaEngineAndroidRuntime(
    context: Context,
    private val brain: ManaBrainBridge,
    private val memoryService: ManaMemoryService,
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
    private val diaryService = run {
        val diaryFile = File(appContext.filesDir, "mana/diary.bin")
        try {
            ManaDiaryService(
                EncryptedFileManaDiaryStore(
                    diaryFile,
                    keyProvider,
                    "mana.diary.v1"
                )
            )
        } catch (error: Exception) {
            val recovery = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    diaryFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "diary"
                )
            }.getOrNull()
            throw IllegalStateException(
                "MANA encrypted Diary could not be opened. Existing entries were not replaced; recovery: ${recovery?.name ?: "unavailable"}",
                error
            )
        }
    }
    private val receptionistPolicy = ManaSmartReceptionistPolicy(
        ManaReceptionistSettings(
            personality = "playful",
            autoAnswerDelay = Duration.ofSeconds(10),
            summarizeCalls = true,
            handleUnknownNumbers = true
        )
    )
    private val lifeManagerService = run {
        val lifeFile = File(appContext.filesDir, "mana/life-manager.bin")
        try {
            ManaLifeManagerService(
                EncryptedFileManaLifeTaskStore(
                    EncryptedFileManaDiaryStore(
                        lifeFile,
                        keyProvider,
                        "mana.life-manager.v1"
                    )
                )
            )
        } catch (error: Exception) {
            val recovery = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    lifeFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "life-manager"
                )
            }.getOrNull()
            throw IllegalStateException(
                "MANA Life Manager encrypted task store could not be opened. Existing tasks were not replaced; recovery: ${recovery?.name ?: "unavailable"}",
                error
            )
        }
    }
    private val security = run {
        val securityFile = File(appContext.filesDir, "mana/security.bin")
        try {
            ManaSecurityService(
                EncryptedFileManaSecurityStore(
                    securityFile,
                    keyProvider,
                    "mana.security.v1"
                )
            )
        } catch (error: Exception) {
            val recovery = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    securityFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "security-policy"
                )
            }.getOrNull()
            throw IllegalStateException(
                "MANA encrypted permission policy could not be opened. Existing grants were not replaced; recovery: ${recovery?.name ?: "unavailable"}",
                error
            )
        }
    }
    private val hydra = ManaHydraRegistry(security)
    private val shogun = ManaShogun(hydra)
    private val androidCapabilities = ManaAndroidCapabilityBridge(appContext, security, hydra).also { it.register() }
    private val contactCapabilities = ManaContactCapabilityBridge(
        ManaContactIntelligence(appContext),
        hydra
    ).also { it.register() }
    private val personality = run {
        val personalityFile = File(appContext.filesDir, "mana/personality.bin")
        try {
            ManaPersonalityService(
                EncryptedFileManaPersonalityStore(
                    EncryptedFileManaDiaryStore(personalityFile, keyProvider, "mana.personality.v1")
                )
            )
        } catch (error: Exception) {
            val recovery = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    personalityFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "personality"
                )
            }.getOrNull()
            android.util.Log.e(
                "MANA-Personality",
                "Encrypted personality state could not be opened; starting a fresh personality record. Recovery: ${recovery?.name ?: "unavailable"}",
                error
            )
            ManaPersonalityService(InMemoryManaPersonalityStore())
        }
    }
    private val skillEvolution = run {
        val skillFile = File(appContext.filesDir, "mana/skills.bin")
        try {
            val store = EncryptedFileManaSkillStore(
                EncryptedFileManaDiaryStore(skillFile, keyProvider, "mana.skills.v1")
            )
            ManaSkillEvolutionEngine(store, shogun, hydra)
        } catch (error: Exception) {
            val recovery = runCatching {
                ManaEncryptedDataRecovery.preserve(
                    skillFile,
                    File(appContext.filesDir, "mana/recovery"),
                    "skills"
                )
            }.getOrNull()
            android.util.Log.e(
                "MANA-Skills",
                "Encrypted skill library could not be opened; using an empty in-memory library. Recovery: ${recovery?.name ?: "unavailable"}",
                error
            )
            ManaSkillEvolutionEngine(InMemoryManaSkillStore(), shogun, hydra)
        }
    }
    private val reasoning = object : ManaReasoningPort {
        override suspend fun respond(request: ManaReasoningRequest): ManaReasoningResult {
            val result = brain.respondDetailed(
                prompt = request.prompt,
                allowCloud = request.allowCloud,
                sensitive = request.sensitive,
                preferredCloudProvider = request.preferredCloudProvider
            )
            return ManaReasoningResult(result.text, result.provider, result.local)
        }

        override suspend fun respondStreaming(
            request: ManaReasoningRequest,
            onChunk: (String) -> Unit
        ): ManaReasoningResult {
            val result = brain.respondDetailed(
                prompt = request.prompt,
                allowCloud = request.allowCloud,
                sensitive = request.sensitive,
                preferredCloudProvider = request.preferredCloudProvider,
                onChunk = onChunk
            )
            return ManaReasoningResult(result.text, result.provider, result.local)
        }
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
    @Volatile private var mcpHttpServer: ManaMcpHttpServer? = null

    init {
        system.register(object : ManaSystemModule {
            override val id = "engine.memory"
            override fun start(context: ManaSystemContext) { context.services["memory"] = memoryService }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.diary"
            override val dependencies = setOf("engine.memory")
            override fun start(context: ManaSystemContext) { context.services["diary"] = diaryService }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.microworld"
            override val dependencies = setOf("engine.memory")
            override fun start(context: ManaSystemContext) { context.services["microworld"] = microworld }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.life-manager"
            override val dependencies = setOf("engine.diary")
            override fun start(context: ManaSystemContext) {
                context.services["life-manager"] = lifeManagerService
            }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.brain"
            override fun start(context: ManaSystemContext) { context.services["reasoning"] = reasoning }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.shogun"
            override val dependencies = setOf("engine.brain", "engine.memory", "engine.microworld", "engine.diary", "engine.life-manager")
            override fun start(context: ManaSystemContext) {
                context.services["shogun"] = shogun
                context.services["hydra"] = hydra
            }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.receptionist-policy"
            override val dependencies = setOf("engine.shogun")
            override fun start(context: ManaSystemContext) {
                context.services["receptionist-policy"] = receptionistPolicy
            }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.android-capabilities"
            override val dependencies = setOf("engine.shogun")
            override fun start(context: ManaSystemContext) {
                context.services["android-capabilities"] = androidCapabilities
            }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.contacts"
            override val dependencies = setOf("engine.shogun")
            override fun start(context: ManaSystemContext) {
                context.services["contact-capabilities"] = contactCapabilities
            }
        })
        system.register(object : ManaSystemModule {
            override val id = "engine.skills"
            override val dependencies = setOf("engine.android-capabilities", "engine.contacts")
            override fun start(context: ManaSystemContext) {
                context.services["verified-skills"] = skillEvolution
            }
        })
        runtime = ManaEngineRuntime(
            system, reasoning, memoryService, microworld, shogun,
            skillEvolution = skillEvolution,
            personality = personality
        )
        ManaCoreCapabilityBridge(
            memory = memoryService,
            diary = diaryService,
            lifeManager = lifeManagerService,
            receptionistPolicy = receptionistPolicy,
            host = object : ManaCoreCapabilityHost {
                override fun engineStatus() = org.json.JSONObject()
                    .put("state", health().state.name)
                    .put("systemPhase", health().systemPhase.name)
                    .put("microworldRevision", health().microworldRevision)
                    .put("activeMemoryItems", health().activeMemoryItems)
                    .put("verifiedSkillCount", health().verifiedSkillCount)
                    .put("lastFailure", health().lastFailure ?: org.json.JSONObject.NULL)

                override fun findSkills(query: String, limit: Int): org.json.JSONArray {
                    val result = org.json.JSONArray()
                    availableSkills(query, limit).forEach { skill ->
                        result.put(
                            org.json.JSONObject()
                                .put("id", skill.id)
                                .put("title", skill.title)
                                .put("description", skill.description)
                                .put("version", skill.version)
                                .put("successCount", skill.successCount)
                                .put("failureCount", skill.failureCount)
                        )
                    }
                    return result
                }

                override fun executeSkill(
                    skillId: String,
                    variables: Map<String, String>
                ): org.json.JSONObject {
                    val report = this@ManaEngineAndroidRuntime.executeSkill(skillId, "owner", variables)
                    val results = org.json.JSONArray()
                    report.results.forEach { result ->
                        results.put(
                            org.json.JSONObject()
                                .put("toolId", result.toolId)
                                .put("output", result.output)
                                .put("completedAt", result.completedAt.toString())
                        )
                    }
                    return org.json.JSONObject()
                        .put("taskId", report.taskId)
                        .put("completed", report.completed)
                        .put("results", results)
                        .put("failure", report.failure ?: org.json.JSONObject.NULL)
                }

                override fun personalitySnapshot(): org.json.JSONObject {
                    val snapshot = this@ManaEngineAndroidRuntime.personalitySnapshot()
                    val preferences = org.json.JSONArray()
                    snapshot.preferences
                        .filter { it.ownerConfirmed || it.evidenceIds.size >= 2 }
                        .forEach { preference ->
                            preferences.put(
                                org.json.JSONObject()
                                    .put("value", preference.value)
                                    .put("ownerConfirmed", preference.ownerConfirmed)
                                    .put("updatedAt", preference.updatedAt.toString())
                            )
                        }
                    val goals = org.json.JSONArray()
                    snapshot.goals.forEach { goal ->
                        goals.put(
                            org.json.JSONObject()
                                .put("id", goal.id)
                                .put("description", goal.description)
                                .put("selfProposed", goal.selfProposed)
                                .put("createdAt", goal.createdAt.toString())
                                .put("completedAt", goal.completedAt?.toString() ?: org.json.JSONObject.NULL)
                        )
                    }
                    val affect = org.json.JSONObject()
                        .put("label", snapshot.affect.label)
                        .put("intensity", snapshot.affect.intensity)
                        .put("reason", snapshot.affect.reason)
                        .put("updatedAt", snapshot.affect.updatedAt.toString())
                    return org.json.JSONObject()
                        .put("modelType", "stored_behavioral_self_model")
                        .put("preferences", preferences)
                        .put("goals", goals)
                        .put("affectModel", affect)
                        .put("updatedAt", snapshot.updatedAt.toString())
                        .put("note", "This is a stored behavioral self-model, not evidence of subjective experience.")
                }

                override fun personalityReflections(limit: Int): org.json.JSONArray {
                    val result = org.json.JSONArray()
                    this@ManaEngineAndroidRuntime.personalitySnapshot().reflections
                        .takeLast(limit)
                        .forEachIndexed { index, reflection ->
                            result.put(
                                org.json.JSONObject()
                                    .put("recentIndex", index)
                                    .put("text", reflection)
                            )
                        }
                    return result
                }

                override fun addPersonalityGoal(
                    description: String,
                    selfProposed: Boolean
                ): org.json.JSONObject {
                    val goal = this@ManaEngineAndroidRuntime.addPersonalityGoal(description, selfProposed)
                    return org.json.JSONObject()
                        .put("id", goal.id)
                        .put("description", goal.description)
                        .put("selfProposed", goal.selfProposed)
                        .put("createdAt", goal.createdAt.toString())
                }

                override fun completePersonalityGoal(id: String): org.json.JSONObject {
                    val goal = this@ManaEngineAndroidRuntime.completePersonalityGoal(id)
                    return org.json.JSONObject()
                        .put("id", goal.id)
                        .put("description", goal.description)
                        .put("completedAt", goal.completedAt?.toString() ?: org.json.JSONObject.NULL)
                }
            },
            security = security,
            hydra = hydra
        ).register()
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
        allowPersonalMemoryToCloud: Boolean = false,
        executeActions: Boolean = true,
        principal: String = "owner",
        onChunk: (String) -> Unit = {}
    ) = runtime.think(
        ManaEngineRequest(
            text = text,
            allowCloud = allowCloud,
            sensitive = sensitive,
            preferredCloudProvider = preferredCloudProvider,
            includePersonalMemory = includePersonalMemory,
            memoryQuery = memoryQuery,
            allowPersonalMemoryToCloud = allowPersonalMemoryToCloud,
            executeActions = executeActions,
            principal = principal
        ), onChunk
    )

    /**
     * Starts/returns MANA's authenticated loopback MCP endpoint for an ACP session.
     * The endpoint is created lazily and shares this process-owned engine lifetime.
     */
    @Synchronized
    internal fun hermesMcpServerConfig(): HermesAcpMcpServerConfig {
        check(runtime.health().state == com.mana.os.core.ManaEngineState.READY) {
            "MANA Engine must be READY before publishing MCP tools to Hermes"
        }
        val server = mcpHttpServer ?: ManaMcpHttpServer(
            ManaMcpCapabilityServer.fromEngine(this)
        ).also { candidate ->
            candidate.start()
            mcpHttpServer = candidate
        }
        return server.configuration()
    }

    fun health(): ManaEngineHealth = runtime.health()

    fun personalitySnapshot() = runtime.personalitySnapshot()
    fun recordPersonalityPreference(value: String, evidenceId: String, explicitlyConfirmedByOwner: Boolean = false) =
        runtime.recordPersonalityPreference(value, evidenceId, explicitlyConfirmedByOwner)
    fun addPersonalityGoal(description: String, selfProposed: Boolean = true) =
        runtime.addPersonalityGoal(description, selfProposed)
    fun completePersonalityGoal(id: String) = runtime.completePersonalityGoal(id)
    fun updatePersonalityAffect(label: String, intensity: Int, reason: String) =
        runtime.updatePersonalityAffect(label, intensity, reason)
    fun addPersonalityReflection(text: String) = runtime.addPersonalityReflection(text)

    internal fun registeredToolIds(): List<String> = runtime.registeredTools()

    internal fun registeredCapabilities(): List<com.mana.os.core.SecurityCapability> =
        runtime.registeredCapabilities()

    internal fun capabilityPolicySnapshot(): com.mana.os.core.ManaSecurityState =
        security.snapshot()

    internal fun setCapabilityPermission(
        resource: String,
        action: com.mana.os.core.SecurityAction,
        allowed: Boolean
    ) {
        require(resource.length in 1..512 && resource.isNotBlank()) { "Invalid MANA capability resource." }
        val capability = com.mana.os.core.SecurityCapability("owner", resource, action)
        if (allowed) {
            security.grant(com.mana.os.core.SecurityGrant(capability))
        } else {
            security.deny(capability)
        }
    }

    internal fun invokeTool(toolId: String, input: String): ManaMcpToolExecution {
        val sensitivity = when (toolId) {
            "contacts.lookup_phone",
            "memory.search_sensitive",
            "memory.remember_sensitive",
            "personality.reflections.read",
            "diary.search",
            "diary.entry.create",
            "diary.entry.update",
            "life.tasks.list",
            "life.task.add",
            "life.task.complete",
            "receptionist.assess_incoming_call" -> DataSensitivity.SENSITIVE
            else -> DataSensitivity.PERSONAL
        }
        val report: ShogunTaskReport = runtime.executeTask(
            ShogunTask(
                id = "mana-mcp-${java.util.UUID.randomUUID()}",
                objective = "MCP invocation of MANA capability $toolId",
                calls = listOf(ManaHydraCall(toolId, "owner", input, sensitivity))
            )
        )
        val output = buildList {
            report.results.forEach { add(it.output) }
            report.failure?.let { add(it) }
        }.joinToString("\n")
        return ManaMcpToolExecution(report.completed, output)
    }

    fun availableSkills(query: String, limit: Int = 5) = runtime.availableSkills(query, limit)

    fun executeSkill(skillId: String, principal: String, variables: Map<String, String> = emptyMap()) =
        runtime.executeSkill(skillId, principal, variables)

    fun learnSkill(draft: com.mana.os.core.ManaSkillDraft, evidence: com.mana.os.core.ManaSkillEvidence) =
        runtime.learnSkill(draft, evidence)

    override fun close() {
        mcpHttpServer?.close()
        mcpHttpServer = null
        runtime.stop()
    }
}
