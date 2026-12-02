package com.mana.rebuild.core.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/**
 * Installs a tokenizer/checkpoint pair as an immutable versioned directory.
 * The active pointer is replaced atomically only after both files validate.
 */
class ManaModelV2Installer(private val modelDirectory: File) {
    sealed interface InstallResult {
        data class Installed(
            val directory: File,
            val checkpointSha256: String,
            val tokenizerSha256: String
        ) : InstallResult
        data class Rejected(val reason: String) : InstallResult
    }

    fun install(checkpointInput: InputStream, tokenizerInput: InputStream): InstallResult {
        var staging: File? = null
        return try {
            val checkpointBytes = readBounded(checkpointInput, MAX_CHECKPOINT_BYTES)
            val tokenizerBytes = readBounded(tokenizerInput, MAX_TOKENIZER_BYTES)

            // Validate both files and their binding before creating or switching versions.
            val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes))
            val checkpoint = ManaModelV2Checkpoint.read(
                ByteArrayInputStream(checkpointBytes), tokenizer.sha256
            )
            ManaModelV2(checkpoint)

            if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
                throw IllegalStateException("Cannot create MANA model directory")
            }
            require(modelDirectory.isDirectory) { "MANA model path is not a directory" }

            val checkpointHash = sha256(checkpointBytes)
            val versionName = VERSION_PREFIX + checkpointHash
            val versionDirectory = File(modelDirectory, versionName)
            if (versionDirectory.exists()) {
                require(versionDirectory.isDirectory &&
                    File(versionDirectory, CHECKPOINT_FILE).readBytes().contentEquals(checkpointBytes) &&
                    File(versionDirectory, TOKENIZER_FILE).readBytes().contentEquals(tokenizerBytes)
                ) { "Existing MANA v2 version directory does not match checkpoint hash" }
            } else {
                staging = Files.createTempDirectory(
                    modelDirectory.toPath(), ".mana-v2-stage-"
                ).toFile()
                writeSynced(File(staging, CHECKPOINT_FILE), checkpointBytes)
                writeSynced(File(staging, TOKENIZER_FILE), tokenizerBytes)
                Files.move(staging.toPath(), versionDirectory.toPath(), ATOMIC_MOVE)
                staging = null
            }

            val previous = readPointer(modelDirectory, ACTIVE_POINTER)
            if (previous != null) {
                validateVersionDirectory(modelDirectory, previous)
                writePointer(modelDirectory, PREVIOUS_POINTER, previous)
            }
            writePointer(modelDirectory, ACTIVE_POINTER, versionName)

            InstallResult.Installed(versionDirectory, checkpointHash, tokenizer.sha256)
        } catch (error: Exception) {
            InstallResult.Rejected(error.message ?: "MANA v2 installation failed")
        } finally {
            staging?.deleteRecursively()
        }
    }

    /** Switches back to the last known active version, after validating its pair. */
    fun rollback(): Boolean {
        return try {
            val current = readPointer(modelDirectory, ACTIVE_POINTER) ?: return false
            val previous = readPointer(modelDirectory, PREVIOUS_POINTER) ?: return false
            val previousDirectory = validateVersionDirectory(modelDirectory, previous)
            val tokenizerBytes = File(previousDirectory, TOKENIZER_FILE).readBytes()
            val checkpointBytes = File(previousDirectory, CHECKPOINT_FILE).readBytes()
            val tokenizer = ManaBPETokenizer.read(ByteArrayInputStream(tokenizerBytes))
            val checkpoint = ManaModelV2Checkpoint.read(
                ByteArrayInputStream(checkpointBytes), tokenizer.sha256
            )
            ManaModelV2(checkpoint)
            writePointer(modelDirectory, ACTIVE_POINTER, previous)
            writePointer(modelDirectory, PREVIOUS_POINTER, current)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "MANA v2 input exceeds size limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun writeSynced(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
    }

    companion object {
        const val CHECKPOINT_FILE = "model.manamdl2"
        const val TOKENIZER_FILE = "tokenizer.json"
        const val ACTIVE_POINTER = "active-v2.txt"
        const val PREVIOUS_POINTER = "previous-v2.txt"
        private const val VERSION_PREFIX = "v2-"
        private const val MAX_CHECKPOINT_BYTES = 512 * 1024 * 1024 + 1024 * 1024 + 12
        private const val MAX_TOKENIZER_BYTES = 16 * 1024 * 1024
        private val VERSION_PATTERN = Regex("^v2-[0-9a-f]{64}$")

        fun activeVersionDirectory(modelDirectory: File): File? =
            readPointer(modelDirectory, ACTIVE_POINTER)?.let {
                validateVersionDirectory(modelDirectory, it)
            }

        private fun readPointer(modelDirectory: File, name: String): String? {
            val pointer = File(modelDirectory, name)
            if (!pointer.isFile) return null
            val value = pointer.readText(Charsets.UTF_8).trim()
            require(VERSION_PATTERN.matches(value)) { "Invalid MANA v2 version pointer" }
            return value
        }

        private fun validateVersionDirectory(modelDirectory: File, versionName: String): File {
            require(VERSION_PATTERN.matches(versionName)) { "Invalid MANA v2 version name" }
            val directory = File(modelDirectory, versionName).canonicalFile
            require(directory.parentFile == modelDirectory.canonicalFile && directory.isDirectory) {
                "MANA v2 version directory is missing or outside model directory"
            }
            require(File(directory, CHECKPOINT_FILE).isFile &&
                File(directory, TOKENIZER_FILE).isFile
            ) { "MANA v2 version is incomplete" }
            return directory
        }

        private fun writePointer(modelDirectory: File, name: String, value: String) {
            val temporary = File.createTempFile("mana-pointer-", ".staging", modelDirectory)
            try {
                FileOutputStream(temporary).use { output ->
                    output.write((value + "\n").toByteArray(Charsets.UTF_8))
                    output.fd.sync()
                }
                Files.move(temporary.toPath(), File(modelDirectory, name).toPath(),
                    ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
        }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
    }
}
