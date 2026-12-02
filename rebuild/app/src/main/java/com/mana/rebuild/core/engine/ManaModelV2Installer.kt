package com.mana.rebuild.core.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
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

    /** Installs one MANAPKG2 file containing both the tokenizer and checkpoint. */
    fun installPackage(packageInput: InputStream): InstallResult {
        return try {
            val packageBytes = readBounded(packageInput, MAX_PACKAGE_BYTES)
            require(packageBytes.size >= 12) { "MANA package is shorter than its prefix" }
            val buffer = ByteBuffer.wrap(packageBytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(PACKAGE_MAGIC.size)
            buffer.get(magic)
            require(magic.contentEquals(PACKAGE_MAGIC)) { "Invalid MANAPKG2 magic" }
            val headerLength = buffer.int
            require(headerLength in 2..MAX_PACKAGE_HEADER_BYTES) {
                "Invalid MANAPKG2 header length"
            }
            val payloadStart = 12L + headerLength
            require(payloadStart <= packageBytes.size) { "Truncated MANAPKG2 header" }
            val header = try {
                JSONObject(String(
                    packageBytes.copyOfRange(12, payloadStart.toInt()),
                    StandardCharsets.UTF_8
                ))
            } catch (error: Exception) {
                throw IllegalArgumentException("Invalid MANAPKG2 header JSON", error)
            }
            require(header.keys().asSequence().toSet() == PACKAGE_HEADER_KEYS) {
                "MANAPKG2 header fields do not match schema"
            }
            require(header.getString("format") == "MANAPKG2" && header.getInt("version") == 2) {
                "Unsupported MANAPKG2 version"
            }
            val tokenizerLength = header.getLong("tokenizer_length")
            val checkpointLength = header.getLong("checkpoint_length")
            require(tokenizerLength in 1..MAX_TOKENIZER_BYTES.toLong()) {
                "Invalid MANAPKG2 tokenizer length"
            }
            require(checkpointLength in 12..MAX_CHECKPOINT_BYTES.toLong()) {
                "Invalid MANAPKG2 checkpoint length"
            }
            val payload = packageBytes.copyOfRange(payloadStart.toInt(), packageBytes.size)
            require(payload.size.toLong() == tokenizerLength + checkpointLength) {
                "MANAPKG2 payload length mismatch or trailing bytes"
            }
            val tokenizerBytes = payload.copyOfRange(0, tokenizerLength.toInt())
            val checkpointBytes = payload.copyOfRange(
                tokenizerLength.toInt(), payload.size
            )
            val tokenizerHash = header.getString("tokenizer_sha256")
            val checkpointHash = header.getString("checkpoint_sha256")
            val payloadHash = header.getString("payload_sha256")
            require(HASH_PATTERN.matches(tokenizerHash) &&
                sha256(tokenizerBytes) == tokenizerHash
            ) { "MANAPKG2 tokenizer SHA-256 mismatch" }
            require(HASH_PATTERN.matches(checkpointHash) &&
                sha256(checkpointBytes) == checkpointHash
            ) { "MANAPKG2 checkpoint SHA-256 mismatch" }
            require(HASH_PATTERN.matches(payloadHash) && sha256(payload) == payloadHash) {
                "MANAPKG2 payload SHA-256 mismatch"
            }
            install(
                ByteArrayInputStream(checkpointBytes),
                ByteArrayInputStream(tokenizerBytes)
            )
        } catch (error: Exception) {
            InstallResult.Rejected(error.message ?: "MANA package rejected")
        }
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
            writePointer(modelDirectory, PREVIOUS_POINTER, current)
            writePointer(modelDirectory, ACTIVE_POINTER, previous)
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
        private const val MAX_CHECKPOINT_BYTES = 512 * 1024 * 1024 + 1024 * 1024 + 12
        private const val MAX_PACKAGE_HEADER_BYTES = 64 * 1024
        private const val MAX_PACKAGE_BYTES = MAX_CHECKPOINT_BYTES + MAX_TOKENIZER_BYTES + MAX_PACKAGE_HEADER_BYTES + 12
        private val PACKAGE_MAGIC = "MANAPKG2".toByteArray(Charsets.US_ASCII)
        private val HASH_PATTERN = Regex("^[0-9a-f]{64}$")
        private val PACKAGE_HEADER_KEYS = setOf(
            "format", "version", "tokenizer_length", "checkpoint_length",
            "tokenizer_sha256", "checkpoint_sha256", "payload_sha256"
        )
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
