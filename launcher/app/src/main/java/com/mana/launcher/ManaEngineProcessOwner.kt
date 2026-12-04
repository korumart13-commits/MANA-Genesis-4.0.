package com.mana.launcher

import android.content.Context
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.EncryptedFileManaLifeTaskStore
import com.mana.os.core.EncryptedFileManaMemoryStore
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.brain.ManaTaskPlanner
import com.mana.brain.ManaPlannerInference
import com.mana.brain.PlannerInferenceResult

/**
 * Process-level owner for the service-created MANA Engine and its shared dependencies.
 * The foreground service and signature-protected Binder bridge share one reference-counted owner.
 */
object ManaEngineProcessOwner {
    private val lock = Any()
    @Volatile private var engine: ManaEngineAndroidRuntime? = null
    @Volatile private var brain: ManaBrainBridge? = null
    @Volatile private var inference: LocalModelRuntime? = null
    @Volatile private var memory: ManaMemoryService? = null
    @Volatile private var diary: ManaDiaryService? = null
    @Volatile private var lifeManager: ManaLifeManagerService? = null
    @Volatile private var lifeReminderScheduler: ManaLifeReminderScheduler? = null
    @Volatile private var cloud: ManaCloudGateway? = null
    @Volatile private var yandex: ManaYandexAiStudioProvider? = null
    @Volatile private var llamaCpp: ManaLlamaCppInferenceProvider? = null
    @Volatile private var planner: ManaTaskPlanner? = null
    private var serviceOwners = 0
    private var modelLoadRequested = false
    private val modelLoadCallbacks = mutableListOf<(Result<String>) -> Unit>()

    fun prepare(
        brainBridge: ManaBrainBridge,
        localInference: LocalModelRuntime,
        memoryService: ManaMemoryService
    ) {
        synchronized(lock) {
            check(engine == null) { "MANA Engine is already running" }
            check(brain == null && inference == null && memory == null && diary == null && lifeManager == null) {
                "MANA Engine dependencies are already prepared; refusing to replace live process resources"
            }
            brain = brainBridge
            inference = localInference
            memory = memoryService
            planner = createPlanner(brainBridge)
        }
    }

    /**
     * Reference-counted ownership shared by the foreground UI service and the
     * signature-protected remote Binder endpoint. Resources are created once per process.
     */
    fun acquire(context: Context, keyProvider: ManaAndroidKeyProvider) {
        synchronized(lock) {
            if (serviceOwners == 0) {
                try {
                    initializeDependenciesFromService(context, keyProvider)
                    initializeFromService(context, keyProvider)
                } catch (error: Exception) {
                    shutdownResourcesLocked()
                    throw error
                }
            }
            serviceOwners += 1
        }
    }

    fun release() {
        synchronized(lock) {
            if (serviceOwners == 0) return
            serviceOwners -= 1
            if (serviceOwners == 0) shutdownResourcesLocked()
        }
    }

    /**
     * Probe optional local inference without downloading or requiring a third-party model.
     * MANA Engine core, memory and deterministic tools remain available when no LLM server
     * is configured. The mandatory offline path is the bundled Qwen3 GGUF via llama.cpp.
     */
    fun ensureSavedModelLoaded(
        context: Context,
        callback: ((Result<String>) -> Unit)? = null
    ) {
        synchronized(lock) {
            callback?.let(modelLoadCallbacks::add)
            if (modelLoadRequested) return
            modelLoadRequested = true
        }
        Thread({
            val app = context.applicationContext
            val result = runCatching {
                val model = ManaGgufModelStore(app).installBundledQwen3()
                val provider = checkNotNull(llamaCpp) {
                    "MANA llama.cpp provider was not initialized."
                }
                check(provider.isAvailable()) {
                    "Bundled Qwen3 is installed, but llama.cpp could not initialize on this device."
                }
                val answer = kotlinx.coroutines.runBlocking {
                    provider.generate("Ответь одним словом: OK")
                }.trim()
                check(answer.isNotBlank()) { "Qwen3 returned an empty response during the offline startup test." }
                "Qwen3 1.7B Q4_K_M installed (${model.bytes} bytes), SHA-256 verified, llama.cpp offline test passed."
            }
            finishModelLoad(result)
        }, "MANA-Qwen3-FirstBoot").apply { isDaemon = true; start() }
    }

    private fun finishModelLoad(result: Result<String>) {
        val callbacks = synchronized(lock) {
            modelLoadRequested = false
            modelLoadCallbacks.toList().also { modelLoadCallbacks.clear() }
        }
        callbacks.forEach { callback -> runCatching { callback(result) } }
    }

    fun initializeDependenciesFromService(context: Context, keyProvider: ManaAndroidKeyProvider) {
        synchronized(lock) {
            if (brain != null && inference != null && memory != null && diary != null && lifeManager != null) return
            val app = context.applicationContext
            val local = LocalModelRuntime(java.io.File(app.cacheDir, "mana-litert-cache"), app)
            val cloudGateway = ManaCloudGateway(app, keyProvider)
            val yandexProvider = ManaYandexAiStudioProvider(app)
            val dolphinProvider = DolphinLocalProvider()
            val llamaProvider = ManaLlamaCppInferenceProvider(app, ManaGgufModelStore(app))
            val brainBridge = ManaBrainBridge(local, listOf(cloudGateway, yandexProvider), listOf(llamaProvider, dolphinProvider))
            val memoryFile = java.io.File(app.filesDir, "mana/memory.bin")
            val memoryService = try {
                ManaMemoryService(
                    EncryptedFileManaMemoryStore(
                        EncryptedFileManaDiaryStore(memoryFile, keyProvider, "mana.memory.v1")
                    )
                )
            } catch (error: Exception) {
                val recoveryCopy = runCatching {
                    ManaEncryptedDataRecovery.preserve(
                        memoryFile,
                        java.io.File(app.filesDir, "mana/recovery"),
                        "memory"
                    )
                }.getOrNull()
                val detail = recoveryCopy?.name ?: "recovery-copy-unavailable"
                throw IllegalStateException(
                    "MANA encrypted memory could not be opened. Original data was not modified; recovery: $detail",
                    error
                )
            }
            val diaryFile = java.io.File(app.filesDir, "mana/diary.bin")
            val diaryService = try {
                ManaDiaryService(EncryptedFileManaDiaryStore(diaryFile, keyProvider, "mana.diary.v1"))
            } catch (error: Exception) {
                val recoveryCopy = runCatching {
                    ManaEncryptedDataRecovery.preserve(
                        diaryFile,
                        java.io.File(app.filesDir, "mana/recovery"),
                        "diary"
                    )
                }.getOrNull()
                val detail = recoveryCopy?.name ?: "recovery-copy-unavailable"
                throw IllegalStateException(
                    "MANA encrypted diary could not be opened. Original data was not modified; recovery: $detail",
                    error
                )
            }
            val lifeTasksFile = java.io.File(app.filesDir, "mana/life-tasks.bin")
            val reminderScheduler = runCatching { ManaLifeReminderScheduler(app) }.getOrNull()
            val lifeManagerService = try {
                ManaLifeManagerService(
                    EncryptedFileManaLifeTaskStore(
                        EncryptedFileManaDiaryStore(lifeTasksFile, keyProvider, "mana.life.v1")
                    ),
                    onTasksChanged = { tasks -> reminderScheduler?.sync(tasks) }
                ).also { manager -> reminderScheduler?.sync(manager.list(includeCompleted = true)) }
            } catch (error: Exception) {
                val recoveryCopy = runCatching {
                    ManaEncryptedDataRecovery.preserve(
                        lifeTasksFile,
                        java.io.File(app.filesDir, "mana/recovery"),
                        "life-tasks"
                    )
                }.getOrNull()
                val detail = recoveryCopy?.name ?: "recovery-copy-unavailable"
                throw IllegalStateException(
                    "MANA Life Manager task store could not be opened. Original data was not modified; recovery: $detail",
                    error
                )
            }
            lifeReminderScheduler = reminderScheduler
            inference = local
            cloud = cloudGateway
            yandex = yandexProvider
            memory = memoryService
            diary = diaryService
            lifeManager = lifeManagerService
            brain = brainBridge
            llamaCpp = llamaProvider
            planner = createPlanner(brainBridge)
        }
    }

    private fun createPlanner(bridge: ManaBrainBridge): ManaTaskPlanner = ManaTaskPlanner(
        ManaPlannerInference { prompt, allowCloud, sensitive ->
            val response = bridge.respondDetailed(prompt, allowCloud = allowCloud, sensitive = sensitive)
            PlannerInferenceResult(response.text, response.provider, response.local)
        }
    )

    fun initializeFromService(context: Context, keyProvider: ManaAndroidKeyProvider): ManaEngineAndroidRuntime {
        synchronized(lock) {
            engine?.let { return it }
            val brainBridge = checkNotNull(brain) { "MANA Brain dependencies were not prepared" }
            val memoryService = checkNotNull(memory) { "MANA memory service was not prepared" }
            val diaryService = checkNotNull(diary) { "MANA diary service was not prepared" }
            val lifeManagerService = checkNotNull(lifeManager) { "MANA Life Manager was not prepared" }
            val runtime = ManaEngineAndroidRuntime(context.applicationContext, brainBridge, memoryService, diaryService, lifeManagerService, keyProvider)
            val health = runtime.start()
            engine = runtime
            if (health.state != com.mana.os.core.ManaEngineState.READY) {
                android.util.Log.w("MANA", "Engine started with limited health: ${health.lastFailure ?: health.state.name}")
            }
            return runtime
        }
    }

    fun isPrepared(): Boolean = synchronized(lock) {
        brain != null && inference != null && memory != null && diary != null && lifeManager != null
    }
    fun isInstalled(): Boolean = engine != null
    fun engineRuntime(): ManaEngineAndroidRuntime? = engine
    fun brainBridge(): ManaBrainBridge? = brain
    fun localModelRuntime(): LocalModelRuntime? = inference
    fun memoryService(): ManaMemoryService? = memory
    fun diaryService(): ManaDiaryService? = diary
    fun lifeManagerService(): ManaLifeManagerService? = lifeManager

    fun refreshLifeReminders() {
        val manager = lifeManager ?: return
        lifeReminderScheduler?.sync(manager.list(includeCompleted = true))
    }
    fun cloudGateway(): ManaCloudGateway? = cloud
    fun yandexProvider(): ManaYandexAiStudioProvider? = yandex
    fun llamaCppProvider(): ManaLlamaCppInferenceProvider? = llamaCpp
    fun taskPlanner(): ManaTaskPlanner? = planner
    fun isRunning(): Boolean = engine?.health()?.state == com.mana.os.core.ManaEngineState.READY

    fun shutdown() {
        synchronized(lock) {
            serviceOwners = 0
            shutdownResourcesLocked()
        }
    }

    private fun shutdownResourcesLocked() {
        runCatching { engine?.close() }
        engine = null
        brain?.shutdown()
        brain = null
        runCatching { llamaCpp?.close() }
        llamaCpp = null
        inference?.shutdown()
        inference = null
        memory = null
        diary = null
        lifeManager = null
        lifeReminderScheduler = null
        cloud = null
        yandex = null
        planner = null
        modelLoadRequested = false
    }
}
