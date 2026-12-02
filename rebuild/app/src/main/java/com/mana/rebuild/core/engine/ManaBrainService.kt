package com.mana.rebuild.core.engine

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import java.io.File
import java.io.FileInputStream\nimport java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bound Android host for the local MANA Brain.
 *
 * Model I/O and inference are serialized on a private worker. The service never
 * downloads a model and only reads the app-private filesDir/mana/models/active.manamdl.
 * Clients must bind explicitly; the service is not exported.
 */
class ManaBrainService : Service() {
    inner class LocalBinder : Binder() {
        fun service(): ManaBrainService = this@ManaBrainService
    }

    private val binder = LocalBinder()
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val engine = ManaBrainEngine()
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

    /** Validates and atomically installs a checkpoint supplied by the app/user. */\n    fun installModel(input: InputStream): CompletableFuture<ManaModelInstaller.InstallResult> =\n        CompletableFuture.supplyAsync({\n            input.use { ManaModelInstaller(File(File(filesDir, "mana"), "models")).install(it) }\n        }, worker)\n\n    /** Loads a previously installed checkpoint; never performs network access. */
    fun loadModel(): CompletableFuture<ManaBrainEngine.LoadResult> =
        CompletableFuture.supplyAsync({
            val file = modelFile
            if (!file.isFile) {
                ManaBrainEngine.LoadResult.Rejected("Local MANA model file is missing")
            } else {
                FileInputStream(file).use(engine::load)
            }
        }, worker)

    /** Reads encrypted local memory on the same serialized worker as model operations. */
    fun loadMemory(): CompletableFuture<com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.ReadResult> =
        CompletableFuture.supplyAsync({ memoryStore.read() }, worker)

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
        val context = contextBuilder.build(query, search, maxPromptTokens = 127, maxMemoryRecords = 3)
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
