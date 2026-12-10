package com.mana.launcher

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Private integrity-checked checkpoints for MANA's encrypted app data.
 * This rolls back MANA app data only; it is not firmware or boot-partition recovery.
 * Android Keystore keys are deliberately not exported.
 */
internal class ManaRecoverySnapshotStore(
    private val dataDirectory: File,
    private val recoveryDirectory: File,
    private val now: () -> Long = System::currentTimeMillis
) {
    data class Snapshot(val file: File, val createdAt: Long, val fileCount: Int, val totalBytes: Long)

    @Synchronized
    fun createSnapshot(): Snapshot {
        val root = dataDirectory.canonicalFile
        ensureDirectory(recoveryDirectory)
        require(recoveryDirectory.canonicalFile != root) { "Recovery directory must be outside MANA data." }
        val sources = collectFiles(root)
        val manifest = Properties()
        var timestamp = now()
        while (File(recoveryDirectory, "mana-snapshot-" + timestamp + ".zip").exists()) timestamp += 1L
        manifest.setProperty("format", FORMAT_VERSION.toString())
        manifest.setProperty("created_at", timestamp.toString())
        manifest.setProperty("entry_count", sources.size.toString())
        var totalBytes = 0L
        sources.forEachIndexed { index, file ->
            val relative = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/')
            val safe = validateRelativePath(relative)
            val length = file.length()
            require(length in 1..MAX_FILE_BYTES) { "MANA file is empty or too large: " + safe }
            totalBytes += length
            require(totalBytes <= MAX_TOTAL_BYTES) { "MANA data exceeds the recovery checkpoint limit." }
            manifest.setProperty("entry." + index + ".path", safe)
            manifest.setProperty("entry." + index + ".bytes", length.toString())
            manifest.setProperty("entry." + index + ".sha256", digest(file))
        }

        val output = File(recoveryDirectory, "mana-snapshot-" + timestamp + ".zip")
        val temp = File.createTempFile("mana-snapshot-", ".part", recoveryDirectory)
        try {
            ZipOutputStream(FileOutputStream(temp).buffered()).use { zip ->
                sources.forEachIndexed { index, file ->
                    val relative = manifest.getProperty("entry." + index + ".path")
                    val expectedLength = manifest.getProperty("entry." + index + ".bytes").toLong()
                    val expectedDigest = manifest.getProperty("entry." + index + ".sha256")
                    require(file.isFile && file.length() == expectedLength) { "MANA data changed while checkpointing: " + relative }
                    zip.putNextEntry(ZipEntry("data/" + relative))
                    val sha = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    FileInputStream(file).use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            require(copied <= expectedLength) { "MANA data grew while checkpointing: " + relative }
                            sha.update(buffer, 0, count)
                            zip.write(buffer, 0, count)
                        }
                    }
                    zip.closeEntry()
                    require(copied == expectedLength && hex(sha.digest()) == expectedDigest) {
                        "MANA data changed while checkpointing: " + relative
                    }
                }
                zip.putNextEntry(ZipEntry(MANIFEST_PATH))
                manifest.store(zip, "MANA encrypted app-data checkpoint")
                zip.closeEntry()
            }
            FileOutputStream(temp, true).use { it.fd.sync() }
            require(temp.length() <= MAX_ARCHIVE_BYTES) { "Recovery checkpoint archive is too large." }
            moveAtomically(temp, output)
            return Snapshot(output.canonicalFile, timestamp, sources.size, totalBytes)
        } catch (error: Exception) {
            temp.delete()
            output.delete()
            throw error
        }
    }

    @Synchronized
    fun listSnapshots(): List<Snapshot> {
        ensureDirectory(recoveryDirectory)
        return recoveryDirectory.listFiles().orEmpty()
            .filter { it.isFile && it.name.matches(Regex("mana-snapshot-[0-9]{10,16}\\.zip")) }
            .mapNotNull { file -> runCatching { inspect(file) }.getOrNull() }
            .sortedByDescending { it.createdAt }
    }

    /** Validate now and defer data replacement until the next cold app start. */
    @Synchronized
    fun scheduleRestore(snapshot: File) {
        val trusted = snapshot.canonicalFile
        require(trusted.parentFile == recoveryDirectory.canonicalFile && trusted.isFile) {
            "Only a checkpoint inside MANA's private recovery directory can be restored."
        }
        inspect(trusted)
        val temp = File(recoveryDirectory, PENDING_RESTORE + ".tmp")
        try {
            val request = Properties().apply {
                setProperty("snapshot", trusted.name)
                setProperty("requested_at", now().toString())
            }
            FileOutputStream(temp).use { output ->
                request.store(output, "Apply after MANA cold restart")
                output.fd.sync()
            }
            moveAtomically(temp, File(recoveryDirectory, PENDING_RESTORE))
        } catch (error: Exception) {
            temp.delete()
            throw error
        }
    }

    /**
     * Called by the single app entry point before Engine/feature services start.
     * It saves current data, stages and verifies every file, then swaps directories.
     * The old data directory is retained intact as a rollback copy.
     */
    @Synchronized
    fun applyPendingRestore(): String? {
        val marker = File(recoveryDirectory, PENDING_RESTORE)
        if (!marker.isFile) return null
        return try {
            val request = Properties().apply { FileInputStream(marker).use { load(it) } }
            val name = request.getProperty("snapshot").orEmpty()
            require(name.matches(Regex("mana-snapshot-[0-9]{10,16}\\.zip"))) { "Invalid pending checkpoint name." }
            val snapshot = File(recoveryDirectory, name).canonicalFile
            require(snapshot.parentFile == recoveryDirectory.canonicalFile) { "Checkpoint escaped recovery storage." }
            val info = inspect(snapshot)
            val safety = createSnapshot()
            val parent = (dataDirectory.parentFile ?: error("MANA data directory has no parent.")).canonicalFile
            val stage = File(parent, ".mana-restore-stage-" + UUID.randomUUID())
            require(!stage.exists() && stage.mkdirs()) { "Cannot create isolated restore staging directory." }
            var oldData: File? = null
            try {
                extractAndVerify(snapshot, stage, info)
                val rollback = File(parent, "mana-rollback-" + now())
                require(!rollback.exists()) { "Rollback target already exists." }
                if (dataDirectory.exists()) {
                    moveAtomically(dataDirectory, rollback)
                    oldData = rollback
                }
                try {
                    moveAtomically(stage, dataDirectory)
                } catch (installFailure: Exception) {
                    if (oldData != null && !dataDirectory.exists()) moveAtomically(oldData, dataDirectory)
                    throw installFailure
                }
                marker.delete()
                "Откат выполнен. Старые данные сохранены в " + (oldData?.name ?: "резервной копии") +
                    "; страховочная точка: " + safety.file.name + ". Перезапусти MANA."
            } finally {
                if (stage.exists()) stage.deleteRecursively()
            }
        } catch (error: Exception) {
            val failed = File(recoveryDirectory, PENDING_RESTORE + ".failed")
            runCatching { moveAtomically(marker, failed) }
            "Откат MANA не выполнен: " + (error.message ?: error.javaClass.simpleName) +
                ". Исходные данные сохранены."
        }
    }

    private fun inspect(file: File): Snapshot {
        require(file.isFile && file.length() in 1..MAX_ARCHIVE_BYTES) { "Checkpoint archive is missing or oversized." }
        ZipFile(file).use { zip ->
            val seen = mutableSetOf<String>()
            val entries = mutableListOf<ZipEntry>()
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                require(seen.add(entry.name)) { "Duplicate checkpoint entry: " + entry.name }
                if (entry.name == MANIFEST_PATH) continue
                require(!entry.isDirectory && entry.name.startsWith("data/")) {
                    "Unexpected checkpoint entry: " + entry.name
                }
                validateRelativePath(entry.name.removePrefix("data/"))
                entries += entry
                require(entries.size <= MAX_ENTRIES) { "Checkpoint contains too many files." }
            }
            val manifestEntry = zip.getEntry(MANIFEST_PATH) ?: error("Checkpoint manifest is missing.")
            require(manifestEntry.size in 1..MAX_MANIFEST_BYTES) { "Checkpoint manifest is invalid." }
            val manifest = Properties().apply { zip.getInputStream(manifestEntry).use { load(it) } }
            require(manifest.getProperty("format")?.toIntOrNull() == FORMAT_VERSION) { "Unsupported checkpoint format." }
            val count = manifest.getProperty("entry_count")?.toIntOrNull() ?: error("Checkpoint entry count is missing.")
            require(count in 0..MAX_ENTRIES && entries.size == count) { "Checkpoint file count does not match the manifest." }
            var total = 0L
            val expectedNames = mutableSetOf(MANIFEST_PATH)
            for (index in 0 until count) {
                val path = validateRelativePath(manifest.getProperty("entry." + index + ".path").orEmpty())
                val bytes = manifest.getProperty("entry." + index + ".bytes")?.toLongOrNull()
                    ?: error("Checkpoint file length is invalid.")
                val sha = manifest.getProperty("entry." + index + ".sha256").orEmpty()
                require(bytes in 1..MAX_FILE_BYTES && sha.matches(Regex("[a-f0-9]{64}"))) {
                    "Checkpoint metadata is invalid for " + path
                }
                total += bytes
                require(total <= MAX_TOTAL_BYTES) { "Checkpoint exceeds the total data limit." }
                val dataEntry = zip.getEntry("data/" + path) ?: error("Checkpoint file is missing: " + path)
                val entryDigest = MessageDigest.getInstance("SHA-256")
                var verifiedBytes = 0L
                zip.getInputStream(dataEntry).use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        verifiedBytes += read
                        require(verifiedBytes <= bytes) { "Checkpoint file expanded beyond its declared length: " + path }
                        entryDigest.update(buffer, 0, read)
                    }
                }
                require(verifiedBytes == bytes && hex(entryDigest.digest()) == sha) {
                    "Checkpoint SHA-256 mismatch: " + path
                }
                expectedNames += "data/" + path
            }
            require(seen == expectedNames) { "Checkpoint contains unmanifested or missing files." }
            val created = manifest.getProperty("created_at")?.toLongOrNull() ?: file.lastModified()
            return Snapshot(file.canonicalFile, created, count, total)
        }
    }

    private fun extractAndVerify(snapshot: File, stage: File, info: Snapshot) {
        ZipFile(snapshot).use { zip ->
            val manifestEntry = zip.getEntry(MANIFEST_PATH) ?: error("Checkpoint manifest is missing.")
            val manifest = Properties().apply { zip.getInputStream(manifestEntry).use { load(it) } }
            for (index in 0 until info.fileCount) {
                val relative = validateRelativePath(manifest.getProperty("entry." + index + ".path").orEmpty())
                val expectedLength = manifest.getProperty("entry." + index + ".bytes").toLong()
                val expectedSha = manifest.getProperty("entry." + index + ".sha256")
                val entry = zip.getEntry("data/" + relative) ?: error("Checkpoint file is missing: " + relative)
                val target = File(stage, relative).canonicalFile
                require(target.toPath().startsWith(stage.canonicalFile.toPath())) { "Checkpoint path escaped staging." }
                ensureDirectory(target.parentFile ?: error("Invalid checkpoint destination."))
                val temp = File.createTempFile("mana-restore-", ".part", target.parentFile)
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(temp).use { output ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                require(copied <= expectedLength) { "Checkpoint file expanded beyond its declared length." }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }
                    require(copied == expectedLength && hex(digest.digest()) == expectedSha) {
                        "Checkpoint SHA-256 mismatch: " + relative
                    }
                    moveAtomically(temp, target)
                } finally {
                    temp.delete()
                }
            }
        }
    }

    private fun collectFiles(root: File): List<File> {
        if (!root.exists()) return emptyList()
        require(root.isDirectory) { "MANA data path is not a directory." }
        val rootPath = root.canonicalFile.toPath()
        val output = mutableListOf<File>()
        val visitedDirectories = mutableSetOf<String>()
        fun walk(directory: File) {
            val canonicalDirectory = directory.canonicalFile
            if (!visitedDirectories.add(canonicalDirectory.path)) return
            canonicalDirectory.listFiles().orEmpty().sortedBy { it.name }.forEach { child ->
                val canonical = child.canonicalFile
                require(canonical.toPath().startsWith(rootPath)) { "MANA data contains an out-of-sandbox path." }
                val relative = rootPath.relativize(canonical.toPath()).toString().replace(File.separatorChar, '/')
                if (child.isDirectory) {
                    val first = relative.substringBefore('/')
                    if (first !in EXCLUDED_DIRECTORIES) walk(child)
                } else if (child.isFile && child.length() > 0L && child.name !in EXCLUDED_FILES &&
                    !child.name.endsWith(".tmp", true) && !child.name.endsWith(".part", true)) {
                    output += canonical
                    require(output.size <= MAX_ENTRIES) { "MANA data contains too many files to checkpoint." }
                }
            }
        }
        walk(root)
        return output
    }

    private fun validateRelativePath(path: String): String {
        require(path.isNotBlank() && path.length <= 240 &&
            !path.startsWith("/") && !path.startsWith("\\") &&
            path.split('/', '\\').none { it.isBlank() || it == "." || it == ".." } &&
            path.matches(Regex("[A-Za-z0-9._/-]+"))) { "Unsafe MANA checkpoint path." }
        return path
    }

    private fun ensureDirectory(file: File) {
        require(file.exists() || file.mkdirs()) { "Cannot create MANA recovery directory." }
        require(file.isDirectory) { "MANA recovery path is not a directory." }
    }

    private fun moveAtomically(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath())
        }
    }

    private fun digest(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha.update(buffer, 0, count)
            }
        }
        return hex(sha.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        const val MAX_FILE_BYTES = 16L * 1024L * 1024L
        const val MAX_TOTAL_BYTES = 64L * 1024L * 1024L
        const val MAX_ARCHIVE_BYTES = 96L * 1024L * 1024L
        private const val MAX_MANIFEST_BYTES = 256L * 1024L
        private const val MAX_ENTRIES = 128
        private const val BUFFER_SIZE = 64 * 1024
        private const val FORMAT_VERSION = 1
        private const val MANIFEST_PATH = "META-INF/mana-snapshot.properties"
        private const val PENDING_RESTORE = "pending-restore.properties"
        private val EXCLUDED_DIRECTORIES = setOf("recovery", "cache", "tmp", "research")
        private val EXCLUDED_FILES = setOf(".nomedia")
    }
}
