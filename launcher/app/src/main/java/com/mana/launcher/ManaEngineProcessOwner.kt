package com.mana.launcher

import android.content.Context
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.EncryptedFileManaMemoryStore
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.os.core.ManaDiaryService
import com.mana.os.core.EncryptedFileManaLifeTaskStore
import com.mana.os.core.ManaLifeManagerService
import com.mana.os.core.EncryptedFileManaAdaptiveKnowledgeStore
import com.mana.os.core.ManaAdaptiveKnowledgeService
import com.mana.os.core.EncryptedFileManaFutureUpdateStore
import com.mana.os.core.ManaFutureUpdateService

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
    @Volatile private var cloud: ManaCloudGateway? = null
    @Volatile private var yandex: ManaYandexAiStudioProvider? = null
    @Volatile private var avatarEmotionJournal: ManaDiaryService? = null
    @Volatile private var diary: ManaDiaryService? = null
    @Volatile private var lifeManager: ManaLifeManagerService? = null
    @Volatile private var adaptiveKnowledge: ManaAdaptiveKnowledgeService? = null
    @Volatile private var futureUpdates: ManaFutureUpdateService? = null
    private val modelLoadCallbacks = mutableListOf<(Result<String>) -> Unit>()
    private var serviceOwners = 0
    private var modelLoadRequested = false

    fun prepare(
        brainBridge: ManaBrainBridge,
        localInference: LocalModelRuntime,
        memoryService: ManaMemoryService
    ) {
        synchronized(lock) {
            check(engine == null) { "MANA Engine is already running" }
            check(brain == null && inference == null && memory == null) {
                "MANA Engine dependencies are already prepared; refusing to replace live process resources"
            }
            brain = brainBridge
            inference = localInference
            memory = memoryService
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
     * Load a previously saved/selected model. Catalog-managed models are hash-verified; model
     * initialization run off the main thread; this method never downloads or accepts a license.
     */
    fun ensureSavedModelLoaded(
        context: Context,
        callback: ((Result<String>) -> Unit)? = null
    ) {
        val app = context.applicationContext
        var startRuntime: LocalModelRuntime? = null
        var immediateResult: Result<String>? = null
        synchronized(lock) {
            val runtime = inference
            when {
                runtime == null -> immediateResult = Result.failure(
                    IllegalStateException("MANA local inference runtime is not initialized.")
                )
                runtime.isReady() -> immediateResult = Result.success(runtime.modelName() ?: "Локальная модель")
                else -> {
                    callback?.let(modelLoadCallbacks::add)
                    if (!modelLoadRequested) {
                        modelLoadRequested = true
                        startRuntime = runtime
                    }
                }
            }
        }
        immediateResult?.let { result ->
            callback?.invoke(result)
            return
        }
        val local = startRuntime ?: return
        Thread({
            try {
                val catalog = ManaModelCatalog(app)
                val model = catalog.verifiedSavedModel()
                    ?: java.io.File(app.filesDir, "mana-models/selected-model.litertlm")
                        .takeIf { it.isFile && it.canRead() }
                if (model == null) {
                    completeModelLoad(Result.failure(IllegalStateException(
                        "Локальная модель ещё не установлена. Импортируй совместимый файл .litertlm в настройках MANA."
                    )))
                    return@Thread
                }
                local.load(model) { result -> completeModelLoad(result) }
            } catch (error: Exception) {
                completeModelLoad(Result.failure(error))
            } catch (error: OutOfMemoryError) {
                completeModelLoad(Result.failure(IllegalStateException(
                    "Недостаточно памяти для загрузки локальной модели MANA.", error
                )))
            }
        }, "MANA-Model-Bootstrap").apply {
            isDaemon = true
            start()
        }
    }

    private fun completeModelLoad(result: Result<String>) {
        val callbacks = synchronized(lock) {
            modelLoadRequested = false
            modelLoadCallbacks.toList().also { modelLoadCallbacks.clear() }
        }
        callbacks.forEach { callback ->
            runCatching { callback(result) }.onFailure {
                android.util.Log.e("MANA-Model", "Model-load callback failed", it)
            }
        }
    }

    fun initializeDependenciesFromService(context: Context, keyProvider: ManaAndroidKeyProvider) {
        synchronized(lock) {
            if (brain != null && inference != null && memory != null) return
            val app = context.applicationContext
            val local = LocalModelRuntime(java.io.File(app.cacheDir, "mana-litert-cache"))
            val cloudGateway = ManaCloudGateway(app, keyProvider)
            val yandexProvider = ManaYandexAiStudioProvider(app)
            val brainBridge = ManaBrainBridge(local, listOf(cloudGateway, yandexProvider))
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
            val diaryService = runCatching {
                ManaDiaryService(
                    EncryptedFileManaDiaryStore(java.io.File(app.filesDir, "mana/diary.bin"), keyProvider)
                )
            }.onFailure { android.util.Log.w("MANA-Diary", "Encrypted diary unavailable", it) }.getOrNull()
            val lifeManagerService = runCatching {
                ManaLifeManagerService(
                    EncryptedFileManaLifeTaskStore(
                        EncryptedFileManaDiaryStore(java.io.File(app.filesDir, "mana/life.bin"), keyProvider, "mana.life.v1")
                    )
                )
            }.onFailure { android.util.Log.w("MANA-Life", "Life Manager unavailable", it) }.getOrNull()
            val adaptiveKnowledgeService = runCatching {
                ManaAdaptiveKnowledgeService(
                    EncryptedFileManaAdaptiveKnowledgeStore(
                        EncryptedFileManaDiaryStore(java.io.File(app.filesDir, "mana/knowledge.bin"), keyProvider, "mana.knowledge.v1")
                    )
                )
            }.onFailure { android.util.Log.w("MANA-Knowledge", "Adaptive knowledge unavailable", it) }.getOrNull()
            val futureUpdateService = runCatching {
                ManaFutureUpdateService(
                    EncryptedFileManaFutureUpdateStore(
                        EncryptedFileManaDiaryStore(java.io.File(app.filesDir, "mana/future-updates.bin"), keyProvider, "mana.future-updates.v1")
                    )
                )
            }.onFailure { android.util.Log.w("MANA-Updates", "Future updates store unavailable", it) }.getOrNull()
            val emotionJournal = runCatching {
                ManaDiaryService(
                    EncryptedFileManaDiaryStore(
                        java.io.File(app.filesDir, "mana/avatar-emotions.bin"),
                        keyProvider,
                        "mana.avatar.emotions.v1"
                    )
                )
            }.onFailure { android.util.Log.w("MANA-Avatar", "Encrypted emotion journal unavailable", it) }
                .getOrNull()
            avatarEmotionJournal = emotionJournal
            ManaAvatarState.setEmotionJournalSink { directive ->
                emotionJournal?.create(
                    title = "Выразительное состояние MANA: ${directive.animationName}",
                    body = "Анимация: ${directive.animationName}\nИнтенсивность: ${directive.intensity}\nПричина решения MANA Brain: ${directive.reason}",
                    tags = setOf("mana:avatar-emotion", "animation:${directive.animationName}")
                )
            }
            inference = local
            cloud = cloudGateway
            yandex = yandexProvider
            memory = memoryService
            diary = diaryService
            lifeManager = lifeManagerService
            adaptiveKnowledge = adaptiveKnowledgeService
            futureUpdates = futureUpdateService
            brain = brainBridge
        }
    }

    fun initializeFromService(context: Context, keyProvider: ManaAndroidKeyProvider): ManaEngineAndroidRuntime {
        synchronized(lock) {
            engine?.let { return it }
            val brainBridge = checkNotNull(brain) { "MANA Brain dependencies were not prepared" }
            val memoryService = checkNotNull(memory) { "MANA memory service was not prepared" }
            val runtime = ManaEngineAndroidRuntime(context.applicationContext, brainBridge, memoryService, keyProvider)
            val health = runtime.start()
            engine = runtime
            if (health.state != com.mana.os.core.ManaEngineState.READY) {
                android.util.Log.w("MANA", "Engine started with limited health: ${health.lastFailure ?: health.state.name}")
            }
            return runtime
        }
    }

    fun isPrepared(): Boolean = synchronized(lock) {
        brain != null && inference != null && memory != null
    }
    fun isInstalled(): Boolean = engine != null
    fun engineRuntime(): ManaEngineAndroidRuntime? = engine
    fun brainBridge(): ManaBrainBridge? = brain
    fun localModelRuntime(): LocalModelRuntime? = inference
    fun memoryService(): ManaMemoryService? = memory
    fun diaryService(): ManaDiaryService? = diary
    fun lifeManagerService(): ManaLifeManagerService? = lifeManager
    fun adaptiveKnowledgeService(): ManaAdaptiveKnowledgeService? = adaptiveKnowledge
    fun futureUpdateService(): ManaFutureUpdateService? = futureUpdates
    fun cloudGateway(): ManaCloudGateway? = cloud
    fun yandexProvider(): ManaYandexAiStudioProvider? = yandex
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
        inference?.shutdown()
        inference = null
        memory = null
        diary = null
        lifeManager = null
        adaptiveKnowledge = null
        futureUpdates = null
        cloud = null
        yandex = null
        avatarEmotionJournal = null
        ManaAvatarState.setEmotionJournalSink(null)
        modelLoadCallbacks.clear()
        modelLoadRequested = false
    }
}
