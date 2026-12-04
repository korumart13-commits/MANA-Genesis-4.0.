package com.mana.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object AgentPrefs {
    private const val PREFS = "mana_agent_settings"
    private const val TOKEN = "bridge_token_encrypted"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun endpoint(context: Context): String = prefs(context).getString("endpoint", "") ?: ""
    fun setEndpoint(context: Context, value: String) { prefs(context).edit().putString("endpoint", value.trim()).apply() }

    fun saveToken(context: Context, value: String): Boolean {
        return try {
            val encrypted = KeystoreVault.encrypt(value.trim())
            prefs(context).edit().putString(TOKEN, encrypted).commit()
        } catch (_: Exception) { false }
    }

    fun token(context: Context): String? {
        val encrypted = prefs(context).getString(TOKEN, null) ?: return null
        return try { KeystoreVault.decrypt(encrypted) } catch (_: Exception) { null }
    }

    fun clearToken(context: Context) { prefs(context).edit().remove(TOKEN).apply() }

    fun observationEnabled(context: Context): Boolean = prefs(context).getBoolean("observation_enabled", false)
    fun setObservationEnabled(context: Context, value: Boolean) { prefs(context).edit().putBoolean("observation_enabled", value).apply() }

    fun autonomous(context: Context): Boolean = prefs(context).getBoolean("autonomous", false)
    fun setAutonomous(context: Context, value: Boolean) { prefs(context).edit().putBoolean("autonomous", value).apply() }

    fun automaticActions(context: Context): Boolean = prefs(context).getBoolean("automatic_actions", false)
    fun setAutomaticActions(context: Context, value: Boolean) { prefs(context).edit().putBoolean("automatic_actions", value).apply() }

    fun shareObservations(context: Context): Boolean = prefs(context).getBoolean("share_observations", false)
    fun setShareObservations(context: Context, value: Boolean) { prefs(context).edit().putBoolean("share_observations", value).apply() }

    fun allowedPackages(context: Context): Set<String> =
        prefs(context).getString("allowed_packages", "")!!.split(",").map { it.trim() }
            .filter { it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) }.toSet()

    fun setAllowedPackages(context: Context, raw: String) {
        val valid = raw.split(",").map { it.trim() }
            .filter { it.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) }.distinct()
        prefs(context).edit().putString("allowed_packages", valid.joinToString(",")).apply()
    }
}

private object KeystoreVault {
    private const val ALIAS = "mana_agent_bridge_token_v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    fun decrypt(value: String): String {
        val parts = value.split(":", limit = 2)
        require(parts.size == 2) { "Invalid encrypted value" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val data = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }
}

object AgentLog {
    private const val LOG_PREFS = "mana_agent_log"
    fun add(context: Context, message: String) {
        val safe = message.replace(Regex("[\\r\\n\\t]"), " ").take(220)
        val p = context.getSharedPreferences(LOG_PREFS, Context.MODE_PRIVATE)
        val old = p.getString("entries", "") ?: ""
        val line = "${System.currentTimeMillis()} | $safe"
        val combined = (old.lines() + line).takeLast(40).joinToString("\n")
        p.edit().putString("entries", combined).apply()
    }
    fun read(context: Context): String =
        context.getSharedPreferences(LOG_PREFS, Context.MODE_PRIVATE).getString("entries", "") ?: ""
    fun clear(context: Context) {
        context.getSharedPreferences(LOG_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
