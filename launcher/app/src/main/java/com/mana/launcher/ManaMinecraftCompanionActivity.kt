package com.mana.launcher

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.MessageDigest

/** Exports the bundled world-side Bedrock Behavior Pack through Android's media store. */
class ManaMinecraftCompanionActivity : Activity() {
    private val foreground = 0xFFEAF4FF.toInt()
    private val muted = 0xFF9CB6D4.toInt()
    private val accent = 0xFF54C8F5.toInt()
    private var exportedUri: Uri? = null
    private var exportedSha256: String? = null
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(text("MANA • MINECRAFT COMPANION", 22, accent, true))
        root.addView(text(
            "Экспортируй Behavior Pack из MANA и открой его штатным импортом Minecraft Bedrock. После импорта включи пакет в тестовом мире. При необходимости Bedrock может потребовать Script API / Beta APIs experiment.",
            12, muted
        ))
        root.addView(text(
            "Команды в мире: !mana help, !mana come, !mana follow, !mana stay, !mana explore, !mana status, !mana hide. Это локальный сценарный Allay-компаньон, а не автономный ИИ-агент: он не добывает ресурсы, не меняет блоки/инвентарь и не управляет боем.",
            13, foreground
        ))
        status = text("Пакет ещё не экспортирован.", 12, foreground)
        root.addView(ScrollView(this).apply { addView(status) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button("Экспортировать MANA_Companion_BP.mcpack") { exportPack() })
        root.addView(button("Открыть Minecraft / импортировать пакет") { openInMinecraft() })
        root.addView(button("Инструкция и ограничения") {
            status.text = installInstructions()
        })
        setContentView(root)
    }

    private fun exportPack() {
        status.text = "Экспортирую подписанный исходным manifest Behavior Pack в Downloads/MANA…"
        Thread({
            val result = runCatching {
                val displayName = "MANA_Companion_BP.mcpack"
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MANA")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Android не создал запись в Downloads/MANA.")
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    val input = assets.open("mana_minecraft/MANA_Companion_BP.mcpack")
                    input.use { source ->
                        contentResolver.openOutputStream(uri, "w")?.use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = source.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                            output.flush()
                        } ?: error("Android не открыл файл назначения.")
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    contentResolver.update(uri, ready, null, null)
                    uri to hash
                } catch (error: Exception) {
                    runCatching { contentResolver.delete(uri, null, null) }
                    throw error
                }
            }
            runOnUiThread {
                result.onSuccess { (uri, hash) ->
                    exportedUri = uri
                    exportedSha256 = hash
                    status.text = buildString {
                        appendLine("ПАКЕТ ЭКСПОРТИРОВАН")
                        appendLine("Downloads/MANA/MANA_Companion_BP.mcpack")
                        appendLine("SHA-256: $hash")
                        appendLine()
                        append(installInstructions())
                    }
                }.onFailure { error ->
                    status.text = "Экспорт не выполнен: ${error.message}"
                }
            }
        }, "MANA-Minecraft-Pack-Export").apply { isDaemon = true; start() }
    }

    private fun openInMinecraft() {
        val uri = exportedUri
        if (uri == null) {
            status.text = "Сначала экспортируй пакет."
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/zip")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newUri(contentResolver, "MANA Bedrock Behavior Pack", uri)
            }
            startActivity(Intent.createChooser(intent, "Импортировать в Minecraft Bedrock"))
        }.onFailure { error ->
            status.append("\n\nНе удалось открыть список приложений: ${error.message}. Пакет остаётся в Downloads/MANA; открой его в файловом менеджере.")
        }
    }

    private fun installInstructions(): String = buildString {
        appendLine("1. Открой экспортированный .mcpack через Minecraft Bedrock.")
        appendLine("2. Создай тестовый мир или открой копию мира; не экспериментируй на единственном основном мире.")
        appendLine("3. В настройках мира включи Behavior Pack MANA Genesis Companion.")
        appendLine("4. Если Bedrock потребует, включи Script API / Beta APIs только в тестовом мире.")
        appendLine("5. В чате мира введи !mana come; команды и ограничения показаны выше.")
        appendLine()
        appendLine("Это world-side Script API prototype. Живой мост Android MANA Brain ↔ Minecraft не подключён; команды не передают данные телефона в мир.")
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(7), 0, dp(7))
            setTextIsSelectable(true)
        }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        setOnClickListener { action() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
