package com.mana.rebuild.core.engine

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bound Android host for the local MANA Brain.
 *
 * Model I/O and inference are serialized on a private worker. The service never
 * downloads a model; v1 and versioned v2 files live under app-private filesDir/mana/models.
 * Clients must bind explicitly; the service is not exported.
 */
class ManaBrainService : Service() {
    inner class LocalBinder : Binder() {
        fun service(): ManaBrainService = this@ManaBrainService
    }

    private val binder = LocalBinder()
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val engine = ManaBrainEngine()
    private val v2Installer by lazy {
        ManaModelV2Installer(File(filesDir, "mana/models"))
    }
    private val memoryStore by lazy {
        com.mana.rebuild.core.memory.ManaEncryptedMemoryStore(File(filesDir, "mana/memory"))
    }
    private val memoryRepository by lazy {
        com.mana.rebuild.core.memory.ManaMemoryRepository(memoryStore)
    }
    private val contextBuilder by lazy { com.mana.rebuild.core.memory.ManaContextBuilder() }

    private val modelFile: File
        get() = File(File(File(filesDir, "mana"), "models"), "active.manamdl")

    override fun onBind(intent: Intent?): IBinder = binder

    fun isReady(): Boolean = engine.isReady

    fun modelVersion(): Int? = engine.modelVersion

    /** Validates and atomically installs a checkpoint supplied by the app/user. */
    fun installModel(input: InputStream): CompletableFuture<ManaModelInstaller.InstallResult> =
        CompletableFuture.supplyAsync({
            input.use { ManaModelInstaller(File(File(filesDir, "mana"), "models")).install(it) }
        }, worker)

    /** Loads a previously installed MANAMDL1 checkpoint; never performs network access. */
    fun loadModel(): CompletableFuture<ManaBrainEngine.LoadResult> =
        CompletableFuture.supplyAsync({
            val file = modelFile
            if (!file.isFile) {
                ManaBrainEngine.LoadResult.Rejected("Local MANA v1 model file is missing")
            } else {
                FileInputStream(file).use(engine::load)
            }
        }, worker)

    /** Installs a tokenizer/checkpoint pair as an immutable, versioned v2 candidate. */
    fun installModelV2(
        checkpoint: InputStream,
        tokenizer: InputStream
    ): CompletableFuture<ManaModelV2Installer.InstallResult> =
        CompletableFuture.supplyAsync({
            checkpoint.use { checkpointStream ->
                tokenizer.use { tokenizerStream ->
                    v2Installer.install(checkpointStream, tokenizerStream)
                }
            }
        }, worker)

    /** Installs a single validated .manapack file containing tokenizer and model weights. */
    fun installModelV2Package(packageInput: InputStream): CompletableFuture<ManaModelV2Installer.InstallResult> =
        CompletableFuture.supplyAsync({
            packageInput.use(v2Installer::installPackage)
        }, worker)

    /** Loads the active v2 version selected by its atomic pointer file. */
    fun loadModelV2(): CompletableFuture<ManaBrainEngine.V2LoadResult> =
        CompletableFuture.supplyAsync({
            val directory = ManaModelV2Installer.activeVersionDirectory(
                File(filesDir, "mana/models")
            )
            if (directory == null) {
                ManaBrainEngine.V2LoadResult.Rejected("No active local MANA v2 model is installed")
            } else {
                val checkpoint = File(directory, ManaModelV2Installer.CHECKPOINT_FILE)
                val tokenizer = File(directory, ManaModelV2Installer.TOKENIZER_FILE)
                FileInputStream(checkpoint).use { checkpointStream ->
                    FileInputStream(tokenizer).use { tokenizerStream ->
                        engine.loadV2(checkpointStream, tokenizerStream)
                    }
                }
            }
        }, worker)

    /** Rolls back to the previous immutable v2 version and reloads it. */
    fun rollbackModelV2(): CompletableFuture<Boolean> = CompletableFuture.supplyAsync({
        if (!v2Installer.rollback()) {
            false
        } else {
            val directory = ManaModelV2Installer.activeVersionDirectory(
                File(filesDir, "mana/models")
            )
            if (directory == null) {
                false
            } else {
                FileInputStream(File(directory, ManaModelV2Installer.CHECKPOINT_FILE)).use { checkpoint ->
                    FileInputStream(File(directory, ManaModelV2Installer.TOKENIZER_FILE)).use { tokenizer ->
                        engine.loadV2(checkpoint, tokenizer) is ManaBrainEngine.V2LoadResult.Loaded
                    }
                }
            }
        }
    }, worker)

    /** Reads encrypted local memory on the same serialized worker as model operations. */
    fun loadMemory(): CompletableFuture<com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.ReadResult> =
        CompletableFuture.supplyAsync({ memoryStore.read() }, worker)

    /** Creates an authenticated encrypted backup in app-private storage. */
    fun backupMemory(): CompletableFuture<com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult> =
        CompletableFuture.supplyAsync({ memoryStore.backup() }, worker)

    /** Restores the authenticated backup and preserves the previous encrypted state. */
    fun restoreMemoryBackup(): CompletableFuture<com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult> =
        CompletableFuture.supplyAsync({ memoryStore.restoreBackup() }, worker)

    /** Persists only records explicitly supplied by the app/user; no network access. */
    fun saveMemory(
        records: List<com.mana.rebuild.core.memory.ManaMemoryRecord>
    ): CompletableFuture<Boolean> = CompletableFuture.supplyAsync({
        memoryStore.write(records)
    }, worker)

    fun remember(record: com.mana.rebuild.core.memory.ManaMemoryRecord): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.Result> =
        CompletableFuture.supplyAsync({ memoryRepository.remember(record) }, worker)

    fun searchMemory(
        query: String,
        nowEpochMs: Long,
        limit: Int = 20
    ): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.SearchResult> =
        CompletableFuture.supplyAsync({ memoryRepository.search(query, nowEpochMs, limit) }, worker)

    fun forgetMemory(id: String): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.Result> =
        CompletableFuture.supplyAsync({ memoryRepository.forget(id) }, worker)

    fun pruneExpiredMemory(nowEpochMs: Long): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.Result> =
        CompletableFuture.supplyAsync({ memoryRepository.pruneExpired(nowEpochMs) }, worker)

    fun collectApprovedTrainingData(
        nowEpochMs: Long,
        limit: Int = 100
    ): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.TrainingCorpus> =
        CompletableFuture.supplyAsync({
            memoryRepository.collectApprovedTrainingData(nowEpochMs, limit)
        }, worker)

    fun setMemoryTrainingConsent(
        id: String,
        approved: Boolean
    ): CompletableFuture<com.mana.rebuild.core.memory.ManaMemoryRepository.Result> =
        CompletableFuture.supplyAsync({ memoryRepository.setTrainingConsent(id, approved) }, worker)

    data class MemoryAwareReply(
        val text: String,
        val usedMemoryIds: List<String>
    )

    /**
     * Retrieves relevant local memories, builds a context bounded to the model's 128-byte-token
     * window, and runs inference on the serialized worker. No data leaves the device.
     */
    fun generateWithMemory(
        query: String,
        nowEpochMs: Long,
        maxNewTokens: Int = 32,
        temperature: Float = 0.8f,
        topK: Int = 20,
        seed: Long = 1L
    ): CompletableFuture<MemoryAwareReply> = CompletableFuture.supplyAsync({
        val search = memoryRepository.search(query, nowEpochMs, limit = 5)
        val promptBudget = ((engine.contextLength ?: 128) - 1).coerceAtLeast(1)
        val context = contextBuilder.build(
            query, search, maxPromptTokens = promptBudget, maxMemoryRecords = 3
        )
        val response = engine.generateText(context.prompt, maxNewTokens, temperature, topK, seed)
        MemoryAwareReply(response, context.includedMemoryIds)
    }, worker)

    /** Runs inference away from the Android main thread. */
    fun generateText(
        prompt: String,
        maxNewTokens: Int = 64,
        temperature: Float = 0.8f,
        topK: Int = 20,
        seed: Long = 1L
    ): CompletableFuture<String> = CompletableFuture.supplyAsync({
        engine.generateText(prompt, maxNewTokens, temperature, topK, seed)
    }, worker)

    fun unloadModel(): CompletableFuture<Unit> = CompletableFuture.supplyAsync({
        engine.unload()
        Unit
    }, worker)

    override fun onDestroy() {
        worker.shutdownNow()
        engine.unload()
        super.onDestroy()
    }
}
