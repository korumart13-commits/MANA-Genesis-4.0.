package com.mana.os.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ManaDiaryEntry(
    val id: String,
    val title: String,
    val body: String,
    val tags: Set<String>,
    val createdAt: Instant,
    val updatedAt: Instant
)

interface ManaDiaryStore {
    fun readAll(): List<ManaDiaryEntry>
    fun writeAll(entries: List<ManaDiaryEntry>)

    /** Atomically applies a read-modify-write transaction to the complete backing store. */
    fun updateAll(transform: (List<ManaDiaryEntry>) -> List<ManaDiaryEntry>) {
        synchronized(this) { writeAll(transform(readAll())) }
    }
}

fun interface ManaSecretKeyProvider {
    fun getOrCreate(alias: String): SecretKey
}

/**
 * AES-256-GCM encrypted diary file store. Production Android integration must
 * provide a key provider backed by Android Keystore; keys are never written here.
 */
class EncryptedFileManaDiaryStore(
    private val file: File,
    private val keys: ManaSecretKeyProvider,
    private val keyAlias: String = KEY_ALIAS
) : ManaDiaryStore {
    // Canonicalize both the JVM lock key and OS lock-file path so aliases/symlinks
    // to the same backing file cannot accidentally use different process locks.
    private val canonicalFile: File = file.canonicalFile
    private val lock: Any = fileLocks.computeIfAbsent(canonicalFile.path) { Any() }
    private val lockFile: File get() = File(canonicalFile.parentFile, canonicalFile.name + ".lock")
    private val lockDepth = ThreadLocal.withInitial { 0 }
    private val random = SecureRandom()

    /**
     * Serializes access across both service instances in this process and other
     * processes sharing the same app-private file. Thread-local depth keeps the
     * read/modify/write helpers re-entrant while the JVM monitor remains held.
     */
    private fun <T> withExclusiveFileLock(block: () -> T): T = synchronized(lock) {
        if (lockDepth.get() > 0) return@synchronized block()
        val parent = file.absoluteFile.parentFile ?: error("Diary path has no parent")
        require(parent.exists() || parent.mkdirs()) { "Cannot create diary directory" }
        java.nio.channels.FileChannel.open(
            lockFile.toPath(),
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.WRITE
        ).use { channel ->
            channel.lock().use {
                lockDepth.set(1)
                try {
                    block()
                } finally {
                    lockDepth.remove()
                }
            }
        }
    }
    private val magic = byteArrayOf(0x4d, 0x41, 0x4e, 0x41, 0x44, 0x31)

    private val previousFile: File get() = File(canonicalFile.parentFile, canonicalFile.name + ".previous")

    override fun readAll(): List<ManaDiaryEntry> = withExclusiveFileLock {
        if (!file.isFile && !previousFile.isFile) return@withExclusiveFileLock emptyList()
        val primary = runCatching { decode(file) }
        if (primary.isSuccess) return@withExclusiveFileLock primary.getOrThrow()
        val primaryFailure = requireNotNull(primary.exceptionOrNull())
        val recovered = runCatching { decode(previousFile) }
        if (recovered.isSuccess) {
            // Keep the damaged primary untouched. The caller can continue from the
            // last authenticated snapshot while diagnostics/recovery preserve evidence.
            return@withExclusiveFileLock recovered.getOrThrow()
        }
        throw IllegalStateException(
            "Neither the current encrypted diary nor its previous checkpoint can be opened.",
            primaryFailure
        ).also { recovered.exceptionOrNull()?.let(it::addSuppressed) }
    }

    private fun decode(source: File): List<ManaDiaryEntry> {
        require(source.isFile && source.length() <= MAX_FILE_BYTES) { "Diary file is missing or exceeds the safe size limit" }
        val payload = source.readBytes()
        require(payload.size > magic.size + 12 + 16) { "Diary file is truncated" }
        require(payload.copyOfRange(0, magic.size).contentEquals(magic)) { "Unknown diary file format" }
        val nonce = payload.copyOfRange(magic.size, magic.size + 12)
        val encrypted = payload.copyOfRange(magic.size + 12, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keys.getOrCreate(keyAlias), GCMParameterSpec(128, nonce))
        cipher.updateAAD(magic)
        val clear = cipher.doFinal(encrypted)
        return DataInputStream(ByteArrayInputStream(clear)).use { input ->
            val count = input.readInt()
            require(count in 0..MAX_ENTRIES) { "Diary entry count is invalid" }
            List(count) {
                val id = input.readUTF()
                require(id.isNotBlank() && id.length <= 128) { "Diary entry ID is invalid" }
                val title = input.readUTF()
                val body = input.readUTF()
                val tagCount = input.readInt()
                require(tagCount in 0..MAX_TAGS) { "Diary tag count is invalid" }
                val tagList = List(tagCount) { input.readUTF() }
                require(tagList.toSet().size == tagList.size) { "Diary entry contains duplicate tags" }
                require(tagList.all { it.length <= MAX_TAG_LENGTH }) { "Diary tag is too long" }
                val tags = tagList.toSet()
                val created = Instant.ofEpochMilli(input.readLong())
                val updated = Instant.ofEpochMilli(input.readLong())
                ManaDiaryEntry(id, title, body, tags, created, updated)
            }.also { entries ->
                require(entries.map { it.id }.toSet().size == entries.size) { "Diary entry IDs must be unique" }
                require(input.available() == 0) { "Unexpected trailing diary data" }
            }
        }
    }

    override fun updateAll(transform: (List<ManaDiaryEntry>) -> List<ManaDiaryEntry>) = withExclusiveFileLock {
        writeAll(transform(readAll()))
    }

    override fun writeAll(entries: List<ManaDiaryEntry>) = withExclusiveFileLock {
        require(entries.size <= MAX_ENTRIES) { "Diary entry limit exceeded" }
        require(entries.all { it.id.isNotBlank() }) { "Diary entry IDs cannot be blank" }
        require(entries.map { it.id }.toSet().size == entries.size) { "Diary entry IDs must be unique" }
        val clearBytes = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(entries.size)
                entries.forEach { entry ->
                    require(entry.title.length <= MAX_TEXT && entry.body.length <= MAX_TEXT && entry.id.length <= 128) { "Diary text is too long" }
                    require(entry.tags.size <= MAX_TAGS) { "Too many diary tags" }
                    output.writeUTF(entry.id)
                    output.writeUTF(entry.title)
                    output.writeUTF(entry.body)
                    output.writeInt(entry.tags.size)
                    entry.tags.sorted().forEach { tag ->
                        require(tag.length <= MAX_TAG_LENGTH) { "Diary tag is too long" }
                        output.writeUTF(tag)
                    }
                    output.writeLong(entry.createdAt.toEpochMilli())
                    output.writeLong(entry.updatedAt.toEpochMilli())
                }
            }
            bytes.toByteArray().also { require(it.size <= MAX_FILE_BYTES) { "Diary data exceeds the safe size limit" } }
        }
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.getOrCreate(keyAlias), GCMParameterSpec(128, nonce))
        cipher.updateAAD(magic)
        val encrypted = cipher.doFinal(clearBytes)
        val parent = file.absoluteFile.parentFile ?: error("Diary path has no parent")
        require(parent.exists() || parent.mkdirs()) { "Cannot create diary directory" }

        // Refresh the previous snapshot only when the current one authenticates.
        // A corrupt current file must never overwrite a known-good recovery copy.
        if (runCatching { decode(file) }.isSuccess) {
            val backupTemp = File.createTempFile("mana-diary-backup-", ".part", parent)
            try {
                FileInputStream(file).use { input ->
                    FileOutputStream(backupTemp).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                moveAtomically(backupTemp, previousFile)
            } finally {
                if (backupTemp.exists()) backupTemp.delete()
            }
        }

        val temp = File.createTempFile("mana-diary-", ".part", parent)
        try {
            FileOutputStream(temp).use { output ->
                output.write(magic)
                output.write(nonce)
                output.write(encrypted)
                output.fd.sync()
            }
            moveAtomically(temp, file)
        } finally {
            if (temp.exists()) temp.delete()
        }
        Unit
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
    companion object {
        private val fileLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()
        private const val KEY_ALIAS = "mana.diary.v1"
        private const val MAX_ENTRIES = 1000
        private const val MAX_TAGS = 32
        private const val MAX_TAG_LENGTH = 256
        private const val MAX_TEXT = 10000
        private const val MAX_FILE_BYTES = 64 * 1024 * 1024
    }
}

class ManaDiaryService(private val store: ManaDiaryStore) {
    private val lock = Any()
    private val entries = linkedMapOf<String, ManaDiaryEntry>()

    init { refreshFromStore() }

    private fun isDiaryEntry(entry: ManaDiaryEntry): Boolean =
        entry.tags.none { it.startsWith("mana:") || it.startsWith("mana.") }

    private fun requireUserDiaryTags(tags: Set<String>) {
        require(tags.none { it.startsWith("mana:") || it.startsWith("mana.") }) {
            "Tags beginning with reserved MANA domain prefixes cannot be assigned to diary entries."
        }
        require(tags.size <= 32 && tags.all { it.length <= 256 }) { "Diary tags exceed storage limits." }
    }

    private fun refreshFromStore() {
        entries.clear()
        store.readAll().filter(::isDiaryEntry).forEach { entries[it.id] = it }
    }

    fun create(title: String, body: String, tags: Set<String> = emptySet(), now: Instant = Instant.now()): ManaDiaryEntry =
        synchronized(lock) {
            require(title.isNotBlank() && body.isNotBlank())
            requireUserDiaryTags(tags)
            val entry = ManaDiaryEntry(java.util.UUID.randomUUID().toString(), title, body, tags, now, now)
            persist(upsert = entry)
            entry
        }

    fun update(id: String, title: String, body: String, tags: Set<String>, now: Instant = Instant.now()): ManaDiaryEntry =
        synchronized(lock) {
            require(title.isNotBlank() && body.isNotBlank())
            requireUserDiaryTags(tags)
            var updated: ManaDiaryEntry? = null
            store.updateAll { current ->
                val diaryEntries = current.filter(::isDiaryEntry)
                val previous = diaryEntries.firstOrNull { it.id == id }
                    ?: error("Diary entry not found")
                updated = previous.copy(title = title, body = body, tags = tags, updatedAt = now)
                current.filterNot(::isDiaryEntry) +
                    diaryEntries.filterNot { it.id == id } + requireNotNull(updated)
            }
            refreshFromStore()
            requireNotNull(updated)
        }

    fun search(query: String): List<ManaDiaryEntry> = synchronized(lock) {
        refreshFromStore()
        val term = query.trim()
        if (term.isEmpty()) entries.values.sortedByDescending { it.updatedAt }
        else entries.values.filter { entry ->
            entry.title.contains(term, true) || entry.body.contains(term, true) ||
                entry.tags.any { it.contains(term, true) }
        }.sortedByDescending { it.updatedAt }
    }

    fun exportText(): String = synchronized(lock) {
        refreshFromStore()
        entries.values.sortedBy { it.createdAt }.joinToString("\n\n") { entry ->
            buildString {
                append("# ").append(entry.title).append('\n')
                append("Date: ").append(entry.createdAt).append('\n')
                if (entry.tags.isNotEmpty()) append("Tags: ").append(entry.tags.sorted().joinToString(", ")).append('\n')
                append('\n').append(entry.body)
            }
        }
    }

    fun delete(id: String, approvedByUser: Boolean) = synchronized(lock) {
        require(approvedByUser) { "Explicit owner approval is required to delete a diary entry" }
        store.updateAll { current ->
            require(current.any { isDiaryEntry(it) && it.id == id }) { "Diary entry not found" }
            current.filterNot { isDiaryEntry(it) && it.id == id }
        }
        refreshFromStore()
    }

    /** Apply only this diary mutation, never a stale snapshot of the whole diary domain. */
    private fun persist(upsert: ManaDiaryEntry? = null, deleteId: String? = null) {
        require(upsert == null || deleteId == null)
        store.updateAll { current ->
            val otherDomains = current.filterNot(::isDiaryEntry)
            val diaryEntries = current.filter(::isDiaryEntry)
            val updatedDiary = when {
                upsert != null -> diaryEntries.filterNot { it.id == upsert.id } + upsert
                deleteId != null -> diaryEntries.filterNot { it.id == deleteId }
                else -> diaryEntries
            }
            otherDomains + updatedDiary
        }
        refreshFromStore()
    }
}

data class ManaMemoryItem(
    val id: String,
    val category: String,
    val content: String,
    val sensitivity: DataSensitivity,
    val createdAt: Instant,
    val expiresAt: Instant? = null,
    val pinned: Boolean = false
)

interface ManaMemoryStore {
    fun readAll(): List<ManaMemoryItem>
    fun writeAll(items: List<ManaMemoryItem>)
    fun updateAll(transform: (List<ManaMemoryItem>) -> List<ManaMemoryItem>) {
        synchronized(this) { writeAll(transform(readAll())) }
    }
}

/** Encrypted file-backed memory store using the same authenticated AES-GCM envelope. */
class EncryptedFileManaMemoryStore(private val diaryStore: ManaDiaryStore) : ManaMemoryStore {
    override fun readAll(): List<ManaMemoryItem> = diaryStore.readAll().filter { "mana:memory" in it.tags }.map { entry ->
        val tags = entry.tags
        val sensitivity = tags.firstOrNull { it.startsWith("sensitivity:") }
            ?.removePrefix("sensitivity:")?.let { runCatching { DataSensitivity.valueOf(it) }.getOrNull() }
            ?: DataSensitivity.PERSONAL
        val expiry = tags.firstOrNull { it.startsWith("expires:") }?.removePrefix("expires:")?.toLongOrNull()
        ManaMemoryItem(
            id = entry.id,
            category = entry.title,
            content = entry.body,
            sensitivity = sensitivity,
            createdAt = entry.createdAt,
            expiresAt = expiry?.let(Instant::ofEpochMilli),
            pinned = "pinned:true" in tags
        )
    }

    override fun writeAll(items: List<ManaMemoryItem>) = updateAll { items }

    override fun updateAll(transform: (List<ManaMemoryItem>) -> List<ManaMemoryItem>) {
        diaryStore.updateAll { current ->
            val memoryItems = current.filter { "mana:memory" in it.tags }.map { entry ->
                val tags = entry.tags
                val sensitivity = tags.firstOrNull { it.startsWith("sensitivity:") }
                    ?.removePrefix("sensitivity:")?.let { runCatching { DataSensitivity.valueOf(it) }.getOrNull() }
                    ?: DataSensitivity.PERSONAL
                val expiry = tags.firstOrNull { it.startsWith("expires:") }?.removePrefix("expires:")?.toLongOrNull()
                ManaMemoryItem(entry.id, entry.title, entry.body, sensitivity, entry.createdAt,
                    expiry?.let(Instant::ofEpochMilli), "pinned:true" in tags)
            }
            val updated = transform(memoryItems)
            require(updated.size <= 10000) { "Memory item limit exceeded" }
            val memoryEntries = updated.map { item ->
                ManaDiaryEntry(
                    id = item.id,
                    title = item.category,
                    body = item.content,
                    tags = setOf(
                        "mana:memory",
                        "sensitivity:${item.sensitivity.name}",
                        "pinned:${item.pinned}",
                        "expires:${item.expiresAt?.toEpochMilli() ?: "none"}"
                    ),
                    createdAt = item.createdAt,
                    updatedAt = item.createdAt
                )
            }
            current.filterNot { "mana:memory" in it.tags } + memoryEntries
        }
    }
}

class ManaMemoryService(private val store: ManaMemoryStore) {
    @Synchronized fun remember(
        category: String,
        content: String,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        expiresAt: Instant? = null,
        pinned: Boolean = false,
        now: Instant = Instant.now()
    ): ManaMemoryItem {
        require(category.isNotBlank() && content.isNotBlank())
        val item = ManaMemoryItem(java.util.UUID.randomUUID().toString(), category, content, sensitivity, now, expiresAt, pinned)
        store.updateAll { current -> current + item }
        return item
    }

    @Synchronized fun recall(query: String = "", now: Instant = Instant.now()): List<ManaMemoryItem> {
        val term = query.trim()
        return store.readAll().filter { item ->
            (item.expiresAt == null || now.isBefore(item.expiresAt)) &&
                (term.isEmpty() || item.category.contains(term, true) || item.content.contains(term, true))
        }.sortedByDescending { it.createdAt }
    }

    @Synchronized fun expiredCandidates(now: Instant = Instant.now()): List<ManaMemoryItem> =
        store.readAll().filter { !it.pinned && it.expiresAt != null && !now.isBefore(it.expiresAt) }

    @Synchronized fun forget(id: String, approvedByUser: Boolean) {
        require(approvedByUser) { "Explicit owner approval is required to forget a memory" }
        var removed = false
        store.updateAll { current ->
            val updated = current.filterNot { it.id == id }.also { removed = it.size != current.size }
            updated
        }
        require(removed) { "Memory item not found" }
    }
}

data class ManaLifeTask(
    val id: String,
    val title: String,
    val dueAt: Instant?,
    val completed: Boolean = false,
    val requiresConfirmation: Boolean = false
)

interface ManaLifeTaskStore {
    fun readAll(): List<ManaLifeTask>
    fun writeAll(tasks: List<ManaLifeTask>)
    fun updateAll(transform: (List<ManaLifeTask>) -> List<ManaLifeTask>) {
        synchronized(this) { writeAll(transform(readAll())) }
    }
}

/** Reuses the encrypted diary file format with a separate file/key alias per data domain. */
class EncryptedFileManaLifeTaskStore(private val diaryStore: ManaDiaryStore) : ManaLifeTaskStore {
    override fun readAll(): List<ManaLifeTask> = diaryStore.readAll().filter { "mana:life-task" in it.tags }.map { entry ->
        val tags = entry.tags
        val due = tags.firstOrNull { it.startsWith("due:") }?.removePrefix("due:")?.toLongOrNull()
        ManaLifeTask(
            id = entry.id,
            title = entry.body,
            dueAt = due?.let(Instant::ofEpochMilli),
            completed = "completed:true" in tags,
            requiresConfirmation = "confirm:true" in tags
        )
    }

    override fun writeAll(tasks: List<ManaLifeTask>) = updateAll { tasks }

    override fun updateAll(transform: (List<ManaLifeTask>) -> List<ManaLifeTask>) {
        diaryStore.updateAll { current ->
            val tasks = current.filter { "mana:life-task" in it.tags }.map { entry ->
                val due = entry.tags.firstOrNull { it.startsWith("due:") }?.removePrefix("due:")?.toLongOrNull()
                ManaLifeTask(entry.id, entry.body, due?.let(Instant::ofEpochMilli),
                    "completed:true" in entry.tags, "confirm:true" in entry.tags)
            }
            val taskEntries = transform(tasks).map { task ->
                val timestamp = Instant.now()
                ManaDiaryEntry(
                    id = task.id,
                    title = "MANA Life Task",
                    body = task.title,
                    tags = setOf(
                        "mana:life-task",
                        "completed:${task.completed}",
                        "confirm:${task.requiresConfirmation}",
                        "due:${task.dueAt?.toEpochMilli() ?: "none"}"
                    ),
                    createdAt = timestamp,
                    updatedAt = timestamp
                )
            }
            current.filterNot { "mana:life-task" in it.tags } + taskEntries
        }
    }
}

class ManaLifeManagerService(private val store: ManaLifeTaskStore? = null) {
    private val localTasks = linkedMapOf<String, ManaLifeTask>()

    @Synchronized fun add(title: String, dueAt: Instant? = null, requiresConfirmation: Boolean = false): ManaLifeTask {
        require(title.isNotBlank())
        val task = ManaLifeTask(java.util.UUID.randomUUID().toString(), title, dueAt, requiresConfirmation = requiresConfirmation)
        if (store == null) localTasks[task.id] = task else store.updateAll { it + task }
        return task
    }

    @Synchronized fun complete(id: String, approvedByUser: Boolean): ManaLifeTask {
        var result: ManaLifeTask? = null
        if (store == null) {
            val task = localTasks[id] ?: error("Task not found")
            if (task.requiresConfirmation) require(approvedByUser) { "Owner confirmation is required for this task" }
            result = task.copy(completed = true)
            localTasks[id] = result!!
        } else {
            store.updateAll { current ->
                val task = current.firstOrNull { it.id == id } ?: error("Task not found")
                if (task.requiresConfirmation) require(approvedByUser) { "Owner confirmation is required for this task" }
                result = task.copy(completed = true)
                current.map { if (it.id == id) result!! else it }
            }
        }
        return result!!
    }

    @Synchronized fun list(includeCompleted: Boolean = false): List<ManaLifeTask> =
        (store?.readAll() ?: localTasks.values.toList())
            .filter { includeCompleted || !it.completed }.sortedBy { it.dueAt ?: Instant.MAX }
}

data class ManaReceptionistSettings(
    val personality: String = "playful",
    val autoAnswerDelay: Duration = Duration.ofSeconds(10),
    val summarizeCalls: Boolean = true,
    val handleUnknownNumbers: Boolean = true
)

data class ManaCallDecision(
    val delay: Duration,
    val unknownCaller: Boolean,
    val offerSummary: Boolean,
    val requiresOwnerConsent: Boolean = true
)

/** Policy only: actual call screening/answering requires Android/OEM telephony roles and consent. */
class ManaSmartReceptionistPolicy(val settings: ManaReceptionistSettings = ManaReceptionistSettings()) {
    fun onIncomingCall(numberKnown: Boolean): ManaCallDecision = ManaCallDecision(
        delay = settings.autoAnswerDelay,
        unknownCaller = !numberKnown && settings.handleUnknownNumbers,
        offerSummary = settings.summarizeCalls,
        requiresOwnerConsent = true
    )
}

data class ManaGameSession(val gameId: String, val startedAt: Instant, val adapterId: String)
enum class ManaGameAction { READ_STATE, MOVE, INTERACT, BUILD, SEND_CHAT }

interface ManaGameAdapter {
    val id: String
    fun supports(gameId: String, action: ManaGameAction): Boolean
    fun execute(gameId: String, action: ManaGameAction, payload: String): String
}

/** Game actions are denied unless an installed adapter supports them and the owner approves. */
class ManaGameIntelligenceService(private val adapters: List<ManaGameAdapter>) {
    private val sessions = linkedMapOf<String, ManaGameSession>()

    @Synchronized fun beginSession(gameId: String, adapterId: String, now: Instant = Instant.now()): ManaGameSession {
        require(gameId.isNotBlank())
        val adapter = adapters.firstOrNull { it.id == adapterId } ?: error("Game adapter is not installed")
        require(adapter.supports(gameId, ManaGameAction.READ_STATE)) { "Adapter does not support this game" }
        return ManaGameSession(gameId, now, adapterId).also { sessions[gameId] = it }
    }

    @Synchronized fun perform(gameId: String, action: ManaGameAction, payload: String = "", ownerApproved: Boolean = false): String {
        val session = sessions[gameId] ?: error("No active game session")
        val adapter = adapters.firstOrNull { it.id == session.adapterId } ?: error("Game adapter disappeared")
        require(adapter.supports(gameId, action)) { "This game action is not supported by the installed adapter" }
        if (action != ManaGameAction.READ_STATE) require(ownerApproved) { "Owner approval is required for game actions" }
        return adapter.execute(gameId, action, payload)
    }

    @Synchronized fun endSession(gameId: String) { sessions.remove(gameId) }
    @Synchronized fun activeSessions(): List<ManaGameSession> = sessions.values.toList()
}

enum class ManaUpdateStage { IDEA, PLANNED, BUILDING, TESTED, OWNER_APPROVED, INSTALLED, REJECTED }
data class ManaUpdateIdea(val id: String, val description: String, val stage: ManaUpdateStage, val updatedAt: Instant)

interface ManaFutureUpdateStore {
    fun readAll(): List<ManaUpdateIdea>
    fun writeAll(ideas: List<ManaUpdateIdea>)
    fun updateAll(transform: (List<ManaUpdateIdea>) -> List<ManaUpdateIdea>) {
        synchronized(this) { writeAll(transform(readAll())) }
    }
}

/** Stores future-update ideas in a dedicated encrypted diary-format file. */
class EncryptedFileManaFutureUpdateStore(private val backing: ManaDiaryStore) : ManaFutureUpdateStore {
    override fun readAll(): List<ManaUpdateIdea> = backing.readAll()
        .filter { "mana.future-update" in it.tags }
        .map { entry ->
            val stageName = entry.tags.firstOrNull { it.startsWith("stage:") }?.removePrefix("stage:")
                ?: ManaUpdateStage.IDEA.name
            ManaUpdateIdea(entry.id, entry.body, ManaUpdateStage.valueOf(stageName), entry.updatedAt)
        }

    override fun writeAll(ideas: List<ManaUpdateIdea>) = updateAll { ideas }

    override fun updateAll(transform: (List<ManaUpdateIdea>) -> List<ManaUpdateIdea>) {
        backing.updateAll { current ->
            val ideas = current.filter { "mana.future-update" in it.tags }.map { entry ->
                val stageName = entry.tags.firstOrNull { it.startsWith("stage:") }?.removePrefix("stage:")
                    ?: ManaUpdateStage.IDEA.name
                ManaUpdateIdea(entry.id, entry.body, ManaUpdateStage.valueOf(stageName), entry.updatedAt)
            }
            val updateEntries = transform(ideas).map { idea ->
                ManaDiaryEntry(
                    id = idea.id,
                    title = "MANA Future Update",
                    body = idea.description,
                    tags = setOf("mana.future-update", "stage:${idea.stage.name}"),
                    createdAt = idea.updatedAt,
                    updatedAt = idea.updatedAt
                )
            }
            current.filterNot { "mana.future-update" in it.tags } + updateEntries
        }
    }
}

class ManaFutureUpdateService(private val store: ManaFutureUpdateStore? = null) {
    private val localIdeas = linkedMapOf<String, ManaUpdateIdea>()

    @Synchronized fun capture(description: String, now: Instant = Instant.now()): ManaUpdateIdea {
        require(description.isNotBlank())
        val idea = ManaUpdateIdea(java.util.UUID.randomUUID().toString(), description, ManaUpdateStage.IDEA, now)
        if (store == null) localIdeas[idea.id] = idea else store.updateAll { it + idea }
        return idea
    }

    @Synchronized fun advance(id: String, target: ManaUpdateStage, ownerApproved: Boolean = false, now: Instant = Instant.now()): ManaUpdateIdea {
        fun transition(idea: ManaUpdateIdea): ManaUpdateIdea {
            val allowed = when (idea.stage) {
                ManaUpdateStage.IDEA -> target == ManaUpdateStage.PLANNED || target == ManaUpdateStage.REJECTED
                ManaUpdateStage.PLANNED -> target == ManaUpdateStage.BUILDING || target == ManaUpdateStage.REJECTED
                ManaUpdateStage.BUILDING -> target == ManaUpdateStage.TESTED || target == ManaUpdateStage.REJECTED
                ManaUpdateStage.TESTED -> target == ManaUpdateStage.OWNER_APPROVED || target == ManaUpdateStage.REJECTED
                ManaUpdateStage.OWNER_APPROVED -> target == ManaUpdateStage.INSTALLED || target == ManaUpdateStage.REJECTED
                ManaUpdateStage.INSTALLED, ManaUpdateStage.REJECTED -> false
            }
            require(allowed) { "Invalid update lifecycle transition: ${idea.stage} -> $target" }
            if (target == ManaUpdateStage.OWNER_APPROVED || target == ManaUpdateStage.INSTALLED || target == ManaUpdateStage.REJECTED) {
                require(ownerApproved) { "Explicit owner approval is required for this transition" }
            }
            return idea.copy(stage = target, updatedAt = now)
        }

        if (store == null) {
            val current = localIdeas[id] ?: error("Update idea not found")
            return transition(current).also { localIdeas[id] = it }
        }

        var result: ManaUpdateIdea? = null
        store.updateAll { current ->
            val idea = current.firstOrNull { it.id == id } ?: error("Update idea not found")
            val next = transition(idea)
            result = next
            current.map { if (it.id == id) next else it }
        }
        return result ?: error("Update transition did not produce a result")
    }

    @Synchronized fun delete(id: String, ownerApproved: Boolean = false) {
        require(ownerApproved) { "Explicit owner approval is required to delete an update idea" }
        if (store == null) require(localIdeas.remove(id) != null) { "Update idea not found" }
        else {
            var removed = false
            store.updateAll { current -> current.filterNot { it.id == id }.also { removed = it.size != current.size } }
            require(removed) { "Update idea not found" }
        }
    }

    @Synchronized fun list(): List<ManaUpdateIdea> = store?.readAll() ?: localIdeas.values.toList()
}
