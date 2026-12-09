package com.mana.rebuild.core.memory

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * App-private encrypted memory store.
 *
 * AES-256-GCM key material stays in AndroidKeyStore. Files are committed with an atomic rename;
 * authentication or format failures are reported and never silently reset.
 */
class ManaEncryptedMemoryStore(private val directory: File) : ManaMemoryStorage {
    sealed class WriteResult {
        data object Success : WriteResult()
        data class Failure(val reason: String) : WriteResult()
    }

    sealed class ReadResult {
        data object Missing : ReadResult()
        data class Success(val records: List<ManaMemoryRecord>) : ReadResult()
        data class Failure(val reason: String) : ReadResult()
    }

    private val file = File(directory, "memory-v1.enc")
    private val tempFile = File(directory, "memory-v1.enc.tmp")

    @Synchronized
    fun read(): ReadResult {
        return try {
        if (!file.isFile) return ReadResult.Missing
        require(file.length() in (HEADER_BYTES + NONCE_BYTES + TAG_BYTES).toLong()..MAX_FILE_BYTES.toLong()) {
            "Encrypted memory file size is invalid"
        }
        val all = FileInputStream(file).use { it.readBytes() }
        require(all[0] == FORMAT_VERSION.toByte()) { "Unsupported encrypted memory format" }
        val nonce = all.copyOfRange(1, 1 + NONCE_BYTES)
        val ciphertext = all.copyOfRange(1 + NONCE_BYTES, all.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, nonce))
        cipher.updateAAD(byteArrayOf(FORMAT_VERSION.toByte()))
        ReadResult.Success(ManaMemoryCodec.decode(cipher.doFinal(ciphertext)))
        } catch (e: Exception) {
            ReadResult.Failure(e.message ?: "Unable to read encrypted memory")
        }
    }

    @Synchronized
    override fun writeRecords(records: List<ManaMemoryRecord>): Boolean = write(records)

    @Synchronized
    override fun readRecords(): List<ManaMemoryRecord>? = when (val result = read()) {
        ReadResult.Missing -> null
        is ReadResult.Success -> result.records
        is ReadResult.Failure -> throw IllegalStateException(result.reason)
    }

    @Synchronized
    fun write(records: List<ManaMemoryRecord>): Boolean =
        writeDetailed(records) is WriteResult.Success

    @Synchronized
    fun writeDetailed(records: List<ManaMemoryRecord>): WriteResult {
        var committed = false
        try {
            val plaintext = ManaMemoryCodec.encode(records)
            directory.mkdirs()
            require(directory.isDirectory) { "Memory directory is unavailable" }
            // AndroidKeyStore with randomizedEncryptionRequired=true must generate the IV.
            // Supplying our own GCMParameterSpec for ENCRYPT_MODE is rejected by Keystore.
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getKey())
            val nonce = requireNotNull(cipher.iv) { "AndroidKeyStore did not return a GCM IV" }
            require(nonce.size == NONCE_BYTES) { "AndroidKeyStore returned an invalid GCM IV" }
            cipher.updateAAD(byteArrayOf(FORMAT_VERSION.toByte()))
            val encrypted = cipher.doFinal(plaintext)
            FileOutputStream(tempFile).use { stream ->
                stream.write(FORMAT_VERSION.toByte().toInt())
                stream.write(nonce)
                stream.write(encrypted)
                stream.fd.sync()
            }
            Files.move(tempFile.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            committed = true
            return WriteResult.Success
        } catch (error: Exception) {
            return WriteResult.Failure(
                error.javaClass.simpleName + ": " + (error.message ?: "write failed")
            )
        } finally {
            if (!committed) tempFile.delete()
        }
    }

    @Synchronized
    fun delete(): Boolean = try {
        (!file.exists() || file.delete()) && (!tempFile.exists() || tempFile.delete())
    } catch (_: Exception) { false }

    private fun getKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "mana.memory.aes.v1"
        const val FORMAT_VERSION = 1
        const val NONCE_BYTES = 12
        const val TAG_BYTES = 16
        const val HEADER_BYTES = 1
        const val MAX_FILE_BYTES = ManaMemoryCodec.MAX_PAYLOAD_BYTES + 64
    }
}
