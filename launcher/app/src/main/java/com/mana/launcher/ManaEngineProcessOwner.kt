package com.mana.launcher

import android.content.Context
import com.mana.os.core.ManaMemoryService
import com.mana.os.core.EncryptedFileManaMemoryStore
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.os.core.ManaDiaryService

/**
 * Process-level owner for the service-created MANA Engine and its shared dependencies.
 * The foreground service and signature-protected Binder bridge share one reference-counted owner.
 */
object ManaEngineProcessOwner {
    private val lock = Any()
    @Volatile private var engine: ManaEngineAndroidRuntime? = null
    @Volatile private var brain: ManaBrainBridge? = null
    @Volatile private var inference: LocalInferenceRuntime? = null
    @Volatile private var memory: ManaMemoryService? = null
    @Volatile private var cloud: ManaCloudGateway? = null
    @Volatile private var yandex: ManaYandexAiStudioProvider? = null
    @Volatile private var avatarEmotionJournal: ManaDiaryService? = null
    private var serviceOwners = 0
    private var modelLoadRequested = false
    private var modelLoadGeneration = 0L

    fun prepare(
        brainBridge: ManaBrainBridge,
        localInference: LocalInferenceRuntime,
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
        val load = synchronized(lock) {
            val runtime = inference ?: return
            if (runtime.isReady() || modelLoadRequested) return
            modelLoadRequested = true
            modelLoadGeneration += 1
            modelLoadGeneration to runtime
        }
        val generation = load.first
        val local = load.second

        fun isCurrentLoad(): Boolean = synchronized(lock) {
            inference === local && modelLoadGeneration == generation && modelLoadRequested
        }
        fun finishCurrentLoad(onCommit: (() -> Unit)? = null): Boolean = synchronized(lock) {
            if (inference !== local || modelLoadGeneration != generation || !modelLoadRequested) {
                false
            } else {
                // Commit the selected filename while the generation is still protected.
                // A concurrent shutdown/restart cannot let a stale callback overwrite it.
                runCatching { onCommit?.invoke() }
                    .onFailure { android.util.Log.w("MANA-Model", "Could not persist selected local model marker.", it) }
                modelLoadRequested = false
                true
            }
        }
        fun notifyLoadResult(result: Result<String>) {
            runCatching { callback?.invoke(result) }
                .onFailure { android.util.Log.w("MANA-Model", "Model-load observer callback failed.", it) }
        }

        Thread({
            try {
                if (!isCurrentLoad()) return@Thread
                val catalog = ManaModelCatalog(app)
                val modelDirectory = java.io.File(app.filesDir, "mana-models").canonicalFile
                modelDirectory.mkdirs()
                val selectedName = com.mana.os.core.ManaLocalModelInventory()
                    .readSelectedFileName(java.io.File(modelDirectory, "selected-model.active"))
                val orderedCandidates = com.mana.os.core.ManaLocalModelInventory().candidates(
                    modelDirectory = modelDirectory,
                    selectedFileName = selectedName,
                    verifiedCatalogModel = runCatching { catalog.verifiedSavedModel() }.getOrNull()
                )
                if (orderedCandidates.isEmpty()) {
                    if (finishCurrentLoad()) notifyLoadResult(Result.failure(
                        IllegalStateException("Нет установленной локальной модели. Импортируй GGUF/LiteRT-LM или установи проверенную модель.")
                    ))
                    return@Thread
                }

                fun tryCandidate(index: Int, failures: List<Throwable>) {
                    if (!isCurrentLoad()) return
                    if (index >= orderedCandidates.size) {
                        val failure = IllegalStateException(
                            "Все доступные локальные модели MANA завершили проверку загрузки с ошибкой."
                        )
                        failures.forEach(failure::addSuppressed)
                        if (finishCurrentLoad()) notifyLoadResult(Result.failure(failure))
                        return
                    }
                    val candidate = orderedCandidates[index]
                    val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                    try {
                        local.load(candidate) modelCallback@{ result ->
                            // Some native adapters may report completion more than once.
                            // Accept only the first terminal result for this candidate.
                            if (!settled.compareAndSet(false, true) || !isCurrentLoad()) {
                                return@modelCallback
                            }
                            result.fold(
                                onSuccess = { loaded ->
                                    val committed = finishCurrentLoad {
                                        // Persist only the filename, never an arbitrary external path.
                                        persistSelectedModel(modelDirectory, candidate.name)
                                    }
                                    if (committed) notifyLoadResult(Result.success(loaded))
                                },
                                onFailure = { error ->
                                    android.util.Log.w(
                                        "MANA-Model",
                                        "Local model failed to initialize; trying the next installed backend: ${candidate.name}",
                                        error
                                    )
                                    tryCandidate(index + 1, failures + error)
                                }
                            )
                        }
                    } catch (error: Exception) {
                        if (settled.compareAndSet(false, true) && isCurrentLoad()) {
                            android.util.Log.w(
                                "MANA-Model",
                                "Local model backend threw while starting candidate: ${candidate.name}",
                                error
                            )
                            tryCandidate(index + 1, failures + error)
                        }
                    }
                }
                tryCandidate(0, emptyList())
            } catch (error: Exception) {
                if (finishCurrentLoad()) notifyLoadResult(Result.failure(error))
            }
        }, "MANA-Model-Bootstrap").apply {
            isDaemon = true
            start()
        }
    }

    fun initializeDependenciesFromService(context: Context, keyProvider: ManaAndroidKeyProvider) {
        synchronized(lock) {
            if (brain != null && inference != null && memory != null) return
            val app = context.applicationContext
            val local = CompositeLocalInferenceRuntime(
                liteRt = LocalModelRuntime(java.io.File(app.cacheDir, "mana-litert-cache")),
                llamaCpp = LlamaCppLocalInferenceRuntime(
                    resourceGovernor = com.mana.os.core.ManaEngineResourceGovernor(
                        ManaAndroidResourceSnapshotProvider(app)
                    )
                )
            )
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
    fun localModelRuntime(): LocalInferenceRuntime? = inference
    fun memoryService(): ManaMemoryService? = memory
    fun cloudGateway(): ManaCloudGateway? = cloud
    fun yandexProvider(): ManaYandexAiStudioProvider? = yandex
    fun isRunning(): Boolean = engine?.health()?.state == com.mana.os.core.ManaEngineState.READY

    fun shutdown() {
        synchronized(lock) {
            serviceOwners = 0
            shutdownResourcesLocked()
        }
    }

    /** Atomically persist only a validated model filename; a crash cannot leave a partial marker. */
    private fun persistSelectedModel(modelDirectory: java.io.File, fileName: String) {
        require(fileName.matches(Regex("[A-Za-z0-9._-]{1,128}"))) {
            "Selected model marker must contain a plain filename"
        }
        val marker = java.io.File(modelDirectory, "selected-model.active")
        val temporary = java.io.File(modelDirectory, "selected-model.active.tmp")
        try {
            java.io.FileOutputStream(temporary).use { output ->
                output.write(fileName.toByteArray(Charsets.US_ASCII))
                output.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(),
                    marker.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temporary.toPath(),
                    marker.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            runCatching { temporary.delete() }
        }
    }

    private fun shutdownResourcesLocked() {
        // Invalidate any asynchronous model-load callbacks before releasing runtimes.
        modelLoadGeneration += 1
        runCatching { engine?.close() }
        engine = null
        brain?.shutdown()
        brain = null
        inference?.shutdown()
        inference = null
        memory = null
        cloud = null
        yandex = null
        avatarEmotionJournal = null
        ManaAvatarState.setEmotionJournalSink(null)
        modelLoadRequested = false
    }
}
