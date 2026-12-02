package com.mana.rebuild

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.mana.rebuild.core.engine.ManaBrainEngine
import com.mana.rebuild.core.engine.ManaBrainService
import com.mana.rebuild.core.engine.ManaModelV2Installer

/** Local-first host screen and one-file MANA model installer. */
class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var installButton: Button
    private var brainService: ManaBrainService? = null
    private var bound = false
    private var installing = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ManaBrainService.LocalBinder ?: run {
                statusView.text = "MANA Brain: ошибка подключения службы"
                return
            }
            val connectedService = binder.service()
            brainService = connectedService
            installButton.isEnabled = true
            statusView.text = "MANA Brain: проверка установленной локальной модели…"
            connectedService.loadModelV2().whenComplete { v2Result, v2Error ->
                if (v2Error == null && v2Result is ManaBrainEngine.V2LoadResult.Loaded) {
                    runOnUiThread { statusView.text = "MANA Brain v2: локальная модель загружена" }
                } else loadV1Fallback(connectedService)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            brainService = null
            installButton.isEnabled = false
            statusView.text = "MANA Brain: служба отключена"
        }
    }

    private fun loadV1Fallback(service: ManaBrainService) {
        runOnUiThread { statusView.text = "MANA Brain: проверка локальной модели v1…" }
        service.loadModel().whenComplete { result, error ->
            runOnUiThread {
                statusView.text = when {
                    error != null -> "MANA Brain: ошибка загрузки модели"
                    result is ManaBrainEngine.LoadResult.Loaded -> "MANA Brain v1: локальная модель загружена"
                    result is ManaBrainEngine.LoadResult.Rejected -> "MANA Brain: модель не установлена. Выберите .manapack."
                    else -> "MANA Brain: неизвестное состояние"
                }
            }
        }
    }

    private fun openModelPicker() {
        if (brainService == null || installing) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/x-binary", "application/zip"))
            putExtra(Intent.EXTRA_TITLE, "Выберите пакет MANA (.manapack)")
        }
        try { startActivityForResult(intent, REQUEST_MODEL_PACKAGE) }
        catch (_: Exception) { statusView.text = "Не удалось открыть выбор файла" }
    }

    @Deprecated("Uses the platform document picker for compatibility with the current minSdk.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_MODEL_PACKAGE || resultCode != RESULT_OK) return
        val uri = data?.data ?: run { statusView.text = "Файл не выбран"; return }
        installPackage(uri)
    }

    private fun installPackage(uri: Uri) {
        val service = brainService ?: run { statusView.text = "MANA Brain ещё не подключён"; return }
        val displayName = queryDisplayName(uri)
        if (displayName != null && !displayName.endsWith(".manapack", ignoreCase = true)) {
            statusView.text = "Нужен файл с расширением .manapack"
            return
        }
        val input = try { contentResolver.openInputStream(uri) } catch (_: Exception) { null }
        if (input == null) { statusView.text = "Не удалось прочитать выбранный файл"; return }
        installing = true
        installButton.isEnabled = false
        statusView.text = "Проверка пакета MANA…\nПожалуйста, не закрывайте приложение."
        service.installModelV2Package(input).whenComplete { result, error ->
            if (error != null) finishInstall("Ошибка установки: ${error.message ?: "неизвестная ошибка"}")
            else when (result) {
                is ManaModelV2Installer.InstallResult.Installed -> {
                    statusView.post { statusView.text = "Пакет проверен. Загрузка MANA Brain v2…" }
                    service.loadModelV2().whenComplete { loadResult, loadError ->
                        val message = when {
                            loadError != null -> "Пакет установлен, но загрузка завершилась ошибкой: ${loadError.message ?: "неизвестная ошибка"}"
                            loadResult is ManaBrainEngine.V2LoadResult.Loaded -> "MANA Brain v2: модель установлена и загружена"
                            loadResult is ManaBrainEngine.V2LoadResult.Rejected -> "Пакет установлен, но модель не загрузилась: ${loadResult.reason}"
                            else -> "Пакет установлен, состояние модели неизвестно"
                        }
                        finishInstall(message)
                    }
                }
                is ManaModelV2Installer.InstallResult.Rejected -> finishInstall("Пакет отклонён: ${result.reason}")
                null -> finishInstall("Установщик не вернул результат")
            }
        }
    }

    private fun finishInstall(message: String) {
        runOnUiThread {
            installing = false
            installButton.isEnabled = brainService != null
            statusView.text = message
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        } catch (_: Exception) { null }
        finally { cursor?.close() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(0xFF071426.toInt())
        }
        val title = TextView(this).apply {
            text = "MANA GENESIS"; textSize = 26f; gravity = Gravity.CENTER
            setTextColor(0xFFEAF4FF.toInt())
        }
        statusView = TextView(this).apply {
            text = "Подключение локального Brain…"; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(0xFFEAF4FF.toInt()); setPadding(0, 28, 0, 28)
        }
        installButton = Button(this).apply {
            text = "Установить модель (.manapack)"; isEnabled = false
            setOnClickListener { openModelPicker() }
        }
        val note = TextView(this).apply {
            text = "Пакет проверяется до активации. Установка выполняется локально; интернет не требуется."
            textSize = 13f; gravity = Gravity.CENTER; setTextColor(0xFF9FC7E8.toInt())
            setPadding(0, 20, 0, 0)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        root.addView(statusView, LinearLayout.LayoutParams(-1, -2))
        root.addView(installButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(note, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        bound = bindService(Intent(this, ManaBrainService::class.java), connection, BIND_AUTO_CREATE)
        if (!bound) statusView.text = "MANA Brain: не удалось подключить службу"
    }
    override fun onStop() {
        if (bound) { unbindService(connection); bound = false; brainService = null }
        super.onStop()
    }

    companion object { private const val REQUEST_MODEL_PACKAGE = 4102 }
}
