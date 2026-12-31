package com.kora.bridge

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/** Narrow IPC endpoint for KORA companion apps. Android enforces the signature permission. */
class KoraBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        return when (method) {
            "health" -> Bundle().apply {
                putString("component", "KORA Bridge")
                putString("version", "1")
                putString("status", "ready")
                putBoolean("chatgpt_direct_connection", false)
            }
            "capabilities" -> Bundle().apply {
                putStringArrayList("capabilities", arrayListOf(
                    "kora_component_ipc",
                    "local_status",
                    "future_memory_adapter",
                    "future_device_diagnostics"
                ))
            }
            else -> Bundle().apply { putString("error", "UNSUPPORTED_METHOD") }
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
