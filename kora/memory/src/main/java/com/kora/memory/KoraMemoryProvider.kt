package com.kora.memory

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted local memory API for companion apps signed with the same KORA certificate. */
class KoraMemoryProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        return try {
            when (method) {
                "health" -> Bundle().apply {
                    putString("component", "KORA Memory")
                    putString("status", "ready")
                    putString("encryption", "AndroidKeyStore AES-256-GCM")
                }
                "remember" -> {
                    val text = extras?.getString("text")?.trim().orEmpty()
                    require(text.isNotEmpty() && text.length <= MAX_ENTRY_CHARS) { "Invalid memory entry." }
                    val tag = extras?.getString("tag")?.trim()?.take(64).orEmpty()
                    val records = readRecords()
                    val item = JSONObject().apply {
                        put("id", java.util.UUID.randomUUID().toString())
                        put("created_at", System.currentTimeMillis())
                        put("tag", tag)
                        put("text", text)
                    }
                    records.put(item)
                    writeRecords(records)
                    Bundle().apply { putString("id", item.getString("id")); putInt("count", records.length()) }
                }
                "search" -> {
                    val query = extras?.getString("query")?.trim().orEmpty().lowercase()
                    require(query.length <= 256) { "Query too long." }
                    val source = readRecords()
                    val matches = JSONArray()
                    for (i in 0 until source.length()) {
                        val item = source.getJSONObject(i)
                        if (query.isEmpty() || item.optString("text").lowercase().contains(query) || item.optString("tag").lowercase().contains(query)) matches.put(item)
                    }
                    Bundle().apply { putString("results", matches.toString()); putInt("count", matches.length()) }
                }
                "count" -> Bundle().apply { putInt("count", readRecords().length()) }
                else -> Bundle().apply { putString("error", "UNSUPPORTED_METHOD") }
            }
        } catch (error: Exception) {
            Bundle().apply { putString("error", error.message ?: "MEMORY_OPERATION_FAILED") }
        }
    }

    private fun readRecords(): JSONArray {
        val file = File(requireNotNull(context).filesDir, "kora-memory.enc")
        if (!file.exists()) return JSONArray()
        val bytes = file.readBytes()
        require(bytes.size >= NONCE_BYTES + 16) { "Encrypted memory file is truncated." }
        val nonce = bytes.copyOfRange(0, NONCE_BYTES)
        val ciphertext = bytes.copyOfRange(NONCE_BYTES, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, nonce))
        return JSONArray(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
    }

    private fun writeRecords(records: JSONArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val nonce = cipher.iv
        val ciphertext = cipher.doFinal(records.toString().toByteArray(Charsets.UTF_8))
        val target = File(requireNotNull(context).filesDir, "kora-memory.enc")
        val temp = File(target.parentFile, "kora-memory.tmp")
        temp.writeBytes(nonce + ciphertext)
        if (!temp.renameTo(target)) {
            target.writeBytes(nonce + ciphertext)
            temp.delete()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val KEY_ALIAS = "kora.memory.aesgcm.v1"
        private const val NONCE_BYTES = 12
        private const val MAX_ENTRY_CHARS = 16_384
    }
}
