package com.mana.rebuild.core.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * Validates a complete checkpoint before replacing the active model file.
 * Staging and destination are in the same directory so the final rename is atomic.
 */
class ManaModelInstaller(private val modelDirectory: File) {
    sealed interface InstallResult {
        data class Installed(val file: File, val bytes: Int) : InstallResult
        data class Rejected(val reason: String) : InstallResult
    }

    fun install(input: InputStream): InstallResult {
        var staged: File? = null
        return try {
            val bytes = readBounded(input)
            // Fully parse and validate before touching the currently installed model.
            ManaModelCheckpoint.read(ByteArrayInputStream(bytes))

            if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
                throw IllegalStateException("Cannot create MANA model directory")
            }
            require(modelDirectory.isDirectory) { "MANA model path is not a directory" }

            staged = File.createTempFile("mana-model-", ".staging", modelDirectory)
            FileOutputStream(staged).use { output ->
                output.write(bytes)
                output.fd.sync()
            }

            val destination = File(modelDirectory, ACTIVE_MODEL_NAME)
            Files.move(staged.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            staged = null
            InstallResult.Installed(destination, bytes.size)
        } catch (error: Exception) {
            InstallResult.Rejected(error.message ?: "MANA model installation failed")
        } finally {
            staged?.delete()
        }
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_MODEL_BYTES) { "MANA model exceeds the 16 MiB limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    companion object {
        const val ACTIVE_MODEL_NAME = "active.manamdl"
        private const val MAX_MODEL_BYTES = 16 * 1024 * 1024
    }
}
