package com.mana.rebuild

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import com.mana.rebuild.core.engine.ManaBrainEngine
import com.mana.rebuild.core.engine.ManaBrainService
import com.mana.rebuild.core.engine.ManaModelV2Installer
import com.mana.rebuild.core.memory.ManaMemoryRecord
import java.util.UUID

/** Local-first host screen, one-file model installer, and on-device chat. */
class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var installButton: Button
    private lateinit var promptInput: EditText
    private lateinit var sendButton: Button
    private lateinit var rememberButton: Button
    private lateinit var memoryButton: Button
    private lateinit var diaryButton: Button
    private lateinit var memorySearchButton: Button
    private lateinit var backupMemoryButton: Button
    private lateinit var restoreMemoryButton: Button
    private lateinit var responseView: TextView
    private var brainService: ManaBrainService? = null
    private var bound = false
    private var installing = false
    private var generating = false
    private var modelReady = false
    private var lastUserPrompt: String? = null
    private val chatTranscript = StringBuilder()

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
                    runOnUiThread {
                        modelReady = true
                        updateChatControls()
                        statusView.text = "MANA Brain v2: локальная модель загружена"
                    }
                } else loadPreviousV2OrFallback(connectedService)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            brainService = null
            modelReady = false
            updateChatControls()
            installButton.isEnabled = false
            statusView.text = "MANA Brain: служба отключена"
        }
    }


    /** If the active v2 model fails to load, restore the previous validated version. */
    private fun loadPreviousV2OrFallback(service: ManaBrainService) {
        statusView.post { statusView.text = "MANA: проверка предыдущей версии для восстановления…" }
        service.rollbackModelV2().whenComplete { restored, rollbackError ->
            if (rollbackError == null && restored == true) {
                service.loadModelV2().whenComplete { result, loadError ->
                    val ready = loadError == null && result is ManaBrainEngine.V2LoadResult.Loaded
                    if (ready) {
                        runOnUiThread {
                            modelReady = true
                            updateChatControls()
                            statusView.text = "MANA восстановила предыдущую локальную версию модели"
                        }
                    } else loadV1Fallback(service)
                }
            } else loadV1Fallback(service)
        }
    }

    private fun loadV1Fallback(service: ManaBrainService) {
        runOnUiThread { statusView.text = "MANA Brain: проверка локальной модели v1…" }
        service.loadModel().whenComplete { result, error ->
            runOnUiThread {
                modelReady = error == null && result is ManaBrainEngine.LoadResult.Loaded
                updateChatControls()
                statusView.text = when {
                    error != null -> "MANA Brain: ошибка загрузки модели"
                    modelReady -> "MANA Brain v1: локальная модель загружена"
                    result is ManaBrainEngine.LoadResult.Rejected -> "MANA Brain: модель не установлена. Выберите .manapack."
                    else -> "MANA Brain: неизвестное состояние"
                }
            }
        }
    }

    private fun updateChatControls() {
        sendButton.isEnabled = modelReady && !generating && !installing && brainService != null
        promptInput.isEnabled = modelReady && !installing && brainService != null
        rememberButton.isEnabled = modelReady && !installing && !generating && brainService != null && !lastUserPrompt.isNullOrBlank()
        memoryButton.isEnabled = !installing && !generating && brainService != null
        diaryButton.isEnabled = !installing && !generating && brainService != null
        memorySearchButton.isEnabled = !installing && !generating && brainService != null
        backupMemoryButton.isEnabled = !installing && !generating && brainService != null
        restoreMemoryButton.isEnabled = !installing && !generating && brainService != null
    }

    private fun sendPrompt() {
        val service = brainService ?: return
        val prompt = promptInput.text.toString().trim()
        if (!modelReady || generating || prompt.isEmpty()) return
        generating = true
        promptInput.setText("")
        lastUserPrompt = prompt
        appendChat("Ты: $prompt\nMANA: думаю локально…\n\n")
        updateChatControls()
        service.generateWithMemory(prompt, System.currentTimeMillis()).whenComplete { reply, error ->
            runOnUiThread {
                generating = false
                val answer = when {
                    error != null -> "Ошибка генерации: ${error.message ?: "неизвестная ошибка"}"
                    reply == null -> "MANA не вернула ответ."
                    else -> reply.text.ifBlank { "Модель вернула пустой ответ." }
                }
                appendChat("MANA: $answer\n\n")
                updateChatControls()
            }
        }
    }


    /** Saves only the user's explicitly selected last prompt; training consent remains false. */
    private fun rememberLastPrompt() {
        val service = brainService ?: return
        val content = lastUserPrompt?.trim().orEmpty()
        if (content.isEmpty() || installing || generating) return
        rememberButton.isEnabled = false
        val now = System.currentTimeMillis()
        val record = ManaMemoryRecord(
            id = UUID.randomUUID().toString(),
            kind = ManaMemoryRecord.Kind.FACT,
            content = content,
            source = "user_explicit_save",
            createdAtEpochMs = now,
            confidence = 1.0f,
            explicitlyApprovedForTraining = false
        )
        service.remember(record).whenComplete { result, error ->
            runOnUiThread {
                statusView.text = when {
                    error != null -> "Память: не удалось сохранить запись"
                    result is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Success -> {
                        lastUserPrompt = null
                        "Память: выбранное сообщение сохранено локально. Для обучения не используется."
                    }
                    result is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Failure ->
                        "Память: ${result.reason}"
                    else -> "Память: запись не сохранена"
                }
                updateChatControls()
            }
        }
    }




    /** Searches encrypted on-device memories through the repository's offline lexical index. */
    private fun searchLocalMemory() {
        val service = brainService ?: return
        val queryInput = EditText(this).apply {
            hint = "Что найти в памяти?"
            setSingleLine(true)
            setPadding(32, 20, 32, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("Поиск по памяти MANA")
            .setView(queryInput)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Найти") { _, _ ->
                val query = queryInput.text.toString().trim()
                if (query.isBlank()) {
                    statusView.text = "Поиск памяти: введи запрос"
                    return@setPositiveButton
                }
                memorySearchButton.isEnabled = false
                service.searchMemory(query, System.currentTimeMillis(), limit = 30)
                    .whenComplete { result, error ->
                        runOnUiThread {
                            memorySearchButton.isEnabled = brainService != null && !installing && !generating
                            when {
                                error != null -> statusView.text = "Поиск памяти: ошибка"
                                result is com.mana.rebuild.core.memory.ManaMemoryRepository.SearchResult.Failure ->
                                    statusView.text = "Поиск памяти: ${result.reason}"
                                result is com.mana.rebuild.core.memory.ManaMemoryRepository.SearchResult.Success -> {
                                    val hits = result.hits
                                    if (hits.isEmpty()) {
                                        AlertDialog.Builder(this)
                                            .setTitle("Результаты поиска")
                                            .setMessage("Совпадений не найдено.")
                                            .setPositiveButton("Закрыть", null)
                                            .show()
                                    } else {
                                        val labels = hits.map { hit ->
                                            val preview = hit.record.content.replace(Regex("\\s+"), " ").take(100)
                                            "${hit.record.kind.name} · ${hit.score}: $preview"
                                        }.toTypedArray()
                                        AlertDialog.Builder(this)
                                            .setTitle("Найдено: ${hits.size}")
                                            .setItems(labels) { _, index ->
                                                val record = hits[index].record
                                                AlertDialog.Builder(this)
                                                    .setTitle(record.kind.name)
                                                    .setMessage(record.content)
                                                    .setPositiveButton("Закрыть", null)
                                                    .show()
                                            }
                                            .setPositiveButton("Закрыть", null)
                                            .show()
                                    }
                                }
                                else -> statusView.text = "Поиск памяти: нет результата"
                            }
                        }
                    }
            }
            .show()
    }

    /** Adds a diary event only after the user explicitly writes and confirms it. */
    private fun openDiaryEntry() {
        val service = brainService ?: return
        if (installing || generating) return
        val entryInput = EditText(this).apply {
            hint = "Что произошло сегодня?"
            setSingleLine(false)
            minLines = 4
            maxLines = 8
            setPadding(32, 20, 32, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("Новая запись в дневник MANA")
            .setView(entryInput)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить локально") { _, _ ->
                val content = entryInput.text.toString().trim()
                if (content.isEmpty()) {
                    statusView.text = "Дневник: пустая запись не сохранена"
                    return@setPositiveButton
                }
                val now = System.currentTimeMillis()
                val record = ManaMemoryRecord(
                    id = UUID.randomUUID().toString(),
                    kind = ManaMemoryRecord.Kind.EVENT,
                    content = content,
                    source = "user_diary",
                    createdAtEpochMs = now,
                    confidence = 1.0f,
                    explicitlyApprovedForTraining = false
                )
                service.remember(record).whenComplete { result, error ->
                    runOnUiThread {
                        statusView.text = when {
                            error != null -> "Дневник: ошибка сохранения"
                            result is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Success ->
                                "Дневник: запись сохранена в зашифрованной памяти устройства"
                            result is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Failure ->
                                "Дневник: ${result.reason}"
                            else -> "Дневник: запись не сохранена"
                        }
                    }
                }
            }
            .show()
    }

    /** Shows locally encrypted memories and requires confirmation before deleting one. */
    private fun showLocalMemory() {
        val service = brainService ?: return
        memoryButton.isEnabled = false
        service.loadMemory().whenComplete { result, error ->
            runOnUiThread {
                memoryButton.isEnabled = brainService != null && !installing && !generating
                if (error != null) {
                    statusView.text = "Память: ошибка чтения"
                    return@runOnUiThread
                }
                when (result) {
                    is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.ReadResult.Success -> {
                        val records = result.records.sortedByDescending { it.createdAtEpochMs }.take(30)
                        if (records.isEmpty()) {
                            AlertDialog.Builder(this)
                                .setTitle("Память MANA")
                                .setMessage("Сохранённых записей пока нет.")
                                .setPositiveButton("Закрыть", null)
                                .show()
                        } else {
                            val labels = records.map { record ->
                                val preview = record.content.replace(Regex("\\s+"), " ").take(90)
                                "${record.kind.name}: $preview"
                            }.toTypedArray()
                            AlertDialog.Builder(this)
                                .setTitle("Локальная память MANA — выберите запись")
                                .setItems(labels) { _, index ->
                                    val selected = records[index]
                                    val consentLabel = if (selected.explicitlyApprovedForTraining) {
                                        "Отозвать согласие на локальное обучение"
                                    } else {
                                        "Разрешить локальное обучение этой записью"
                                    }
                                    AlertDialog.Builder(this)
                                        .setTitle("Запись памяти · ${selected.kind.name}")
                                        .setMessage(
                                            selected.content.take(500) +
                                                "\n\nИспользование для обучения: " +
                                                if (selected.explicitlyApprovedForTraining) "разрешено" else "запрещено"
                                        )
                                        .setNeutralButton(consentLabel) { _, _ ->
                                            val approve = !selected.explicitlyApprovedForTraining
                                            val confirmation = if (approve) {
                                                "Разрешить включать эту запись в будущие локальные обучающие наборы MANA? Запись останется на устройстве; отправки в интернет не будет."
                                            } else {
                                                "Отозвать согласие? Эта запись больше не будет включаться в будущие локальные обучающие наборы."
                                            }
                                            AlertDialog.Builder(this)
                                                .setTitle("Согласие на обучение")
                                                .setMessage(confirmation)
                                                .setNegativeButton("Отмена", null)
                                                .setPositiveButton(if (approve) "Разрешить" else "Отозвать") { _, _ ->
                                                    service.setMemoryTrainingConsent(selected.id, approve)
                                                        .whenComplete { consentResult, consentError ->
                                                            runOnUiThread {
                                                                statusView.text = when {
                                                                    consentError != null -> "Память: не удалось изменить согласие"
                                                                    consentResult is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Success ->
                                                                        if (approve) "Память: согласие на локальное обучение сохранено" else "Память: согласие отозвано"
                                                                    consentResult is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Failure ->
                                                                        "Память: ${consentResult.reason}"
                                                                    else -> "Память: запись не найдена"
                                                                }
                                                            }
                                                        }
                                                }
                                                .show()
                                        }
                                        .setNegativeButton("Закрыть", null)
                                        .setPositiveButton("Удалить") { _, _ ->
                                            AlertDialog.Builder(this)
                                                .setTitle("Удалить запись?")
                                                .setMessage("Запись будет удалена из локальной памяти без возможности отмены.")
                                                .setNegativeButton("Отмена", null)
                                                .setPositiveButton("Удалить") { _, _ ->
                                                    service.forgetMemory(selected.id).whenComplete { deletion, deleteError ->
                                                        runOnUiThread {
                                                            statusView.text = when {
                                                                deleteError != null -> "Память: ошибка удаления"
                                                                deletion is com.mana.rebuild.core.memory.ManaMemoryRepository.Result.Success ->
                                                                    "Память: запись удалена"
                                                                else -> "Память: запись не удалена"
                                                            }
                                                        }
                                                    }
                                                }
                                                .show()
                                        }
                                        .show()
                                }
                                .setPositiveButton("Закрыть", null)
                                .show()
                        }
                    }
                    com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.ReadResult.Missing -> {
                        AlertDialog.Builder(this)
                            .setTitle("Память MANA")
                            .setMessage("Сохранённых записей пока нет.")
                            .setPositiveButton("Закрыть", null)
                            .show()
                    }
                    is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.ReadResult.Failure -> {
                        statusView.text = "Память: ${result.reason}"
                    }
                    null -> statusView.text = "Память: результат чтения отсутствует"
                }
            }
        }
    }

    /** Creates an authenticated encrypted backup without exporting plaintext. */
    private fun backupLocalMemory() {
        val service = brainService ?: return
        backupMemoryButton.isEnabled = false
        service.backupMemory().whenComplete { result, error ->
            runOnUiThread {
                statusView.text = when {
                    error != null -> "Резервная копия памяти: ошибка"
                    result is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult.Success ->
                        "Зашифрованная резервная копия памяти создана на устройстве"
                    result is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult.Failure ->
                        "Резервная копия памяти: ${result.reason}"
                    else -> "Резервная копия памяти не создана"
                }
                updateChatControls()
            }
        }
    }

    /** Restore requires confirmation and keeps a pre-restore encrypted safety copy. */
    private fun restoreLocalMemory() {
        AlertDialog.Builder(this)
            .setTitle("Восстановить память MANA?")
            .setMessage("Текущая память будет заменена зашифрованной резервной копией. Перед заменой MANA сохранит текущую версию как резервную копию восстановления. Продолжить?")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Восстановить") { _, _ ->
                val service = brainService ?: return@setPositiveButton
                restoreMemoryButton.isEnabled = false
                service.restoreMemoryBackup().whenComplete { result, error ->
                    runOnUiThread {
                        statusView.text = when {
                            error != null -> "Восстановление памяти: ошибка"
                            result is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult.Success ->
                                "Память восстановлена. Предыдущая версия сохранена отдельно."
                            result is com.mana.rebuild.core.memory.ManaEncryptedMemoryStore.WriteResult.Failure ->
                                "Восстановление памяти: ${result.reason}"
                            else -> "Резервная копия не восстановлена"
                        }
                        updateChatControls()
                    }
                }
            }
            .show()
    }

    /** Keeps a bounded in-memory transcript for the current screen; it is not persisted. */
    private fun appendChat(text: String) {
        chatTranscript.append(text)
        if (chatTranscript.length > MAX_TRANSCRIPT_CHARS) {
            chatTranscript.delete(0, chatTranscript.length - MAX_TRANSCRIPT_CHARS)
        }
        responseView.text = chatTranscript.toString()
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
        val previousModelReady = modelReady
        installing = true
        installButton.isEnabled = false
        updateChatControls()
        statusView.text = "Проверка пакета MANA…\nПожалуйста, не закрывайте приложение."
        service.installModelV2Package(input).whenComplete { result, error ->
            if (error != null) finishInstall("Ошибка установки: ${error.message ?: "неизвестная ошибка"}", previousModelReady)
            else when (result) {
                is ManaModelV2Installer.InstallResult.Installed -> {
                    statusView.post { statusView.text = "Пакет проверен. Загрузка MANA Brain v2…" }
                    service.loadModelV2().whenComplete { loadResult, loadError ->
                        val ready = loadError == null && loadResult is ManaBrainEngine.V2LoadResult.Loaded
                        if (ready) {
                            finishInstall("MANA Brain v2: модель установлена и загружена", true)
                        } else {
                            service.rollbackModelV2().whenComplete { restored, rollbackError ->
                                if (rollbackError == null && restored == true) {
                                    service.loadModelV2().whenComplete { previousResult, previousError ->
                                        val recovered = previousError == null &&
                                            previousResult is ManaBrainEngine.V2LoadResult.Loaded
                                        val detail = when {
                                            recovered -> "Новая модель не загрузилась; предыдущая версия восстановлена."
                                            loadError != null -> "Ошибка загрузки модели: ${loadError.message ?: "неизвестная ошибка"}"
                                            loadResult is ManaBrainEngine.V2LoadResult.Rejected -> loadResult.reason
                                            else -> "Неизвестная ошибка загрузки модели"
                                        }
                                        finishInstall("MANA: $detail", recovered)
                                    }
                                } else {
                                    val detail = when {
                                        loadError != null -> loadError.message ?: "ошибка загрузки"
                                        loadResult is ManaBrainEngine.V2LoadResult.Rejected -> loadResult.reason
                                        else -> "неизвестная ошибка"
                                    }
                                    finishInstall("Пакет установлен, но модель не загрузилась: $detail", previousModelReady)
                                }
                            }
                        }
                    }
                }
                is ManaModelV2Installer.InstallResult.Rejected -> finishInstall("Пакет отклонён: ${result.reason}", previousModelReady)
                null -> finishInstall("Установщик не вернул результат", previousModelReady)
            }
        }
    }

    private fun finishInstall(message: String, ready: Boolean) {
        runOnUiThread {
            installing = false
            modelReady = ready
            installButton.isEnabled = brainService != null
            statusView.text = message
            updateChatControls()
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
            setTextColor(0xFFEAF4FF.toInt()); setPadding(0, 20, 0, 20)
        }
        installButton = Button(this).apply {
            text = "Установить модель (.manapack)"; isEnabled = false
            setOnClickListener { openModelPicker() }
        }
        promptInput = EditText(this).apply {
            hint = "Напиши сообщение MANA"
            textSize = 16f
            setTextColor(0xFFEAF4FF.toInt())
            setHintTextColor(0xFF9FC7E8.toInt())
            setSingleLine(false)
            minLines = 2
            maxLines = 4
            isEnabled = false
        }
        sendButton = Button(this).apply {
            text = "Отправить в MANA"; isEnabled = false
            setOnClickListener { sendPrompt() }
        }
        rememberButton = Button(this).apply {
            text = "Запомнить моё последнее сообщение"; isEnabled = false
            setOnClickListener { rememberLastPrompt() }
        }
        memoryButton = Button(this).apply {
            text = "Моя локальная память"; isEnabled = false
            setOnClickListener { showLocalMemory() }
        }
        diaryButton = Button(this).apply {
            text = "Запись в дневник"; isEnabled = false
            setOnClickListener { openDiaryEntry() }
        }
        memorySearchButton = Button(this).apply {
            text = "Найти в памяти"; isEnabled = false
            setOnClickListener { searchLocalMemory() }
        }
        backupMemoryButton = Button(this).apply {
            text = "Создать резервную копию памяти"; isEnabled = false
            setOnClickListener { backupLocalMemory() }
        }
        restoreMemoryButton = Button(this).apply {
            text = "Восстановить память"; isEnabled = false
            setOnClickListener { restoreLocalMemory() }
        }
        responseView = TextView(this).apply {
            text = "История этого экрана хранится только до закрытия приложения."
            textSize = 15f
            setTextColor(0xFFEAF4FF.toInt())
            setPadding(0, 16, 0, 16)
            gravity = Gravity.START
        }
        val note = TextView(this).apply {
            text = "Модель и память работают локально. Интернет для чата не требуется."
            textSize = 13f; gravity = Gravity.CENTER; setTextColor(0xFF9FC7E8.toInt())
            setPadding(0, 12, 0, 0)
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        root.addView(statusView, LinearLayout.LayoutParams(-1, -2))
        root.addView(installButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(promptInput, LinearLayout.LayoutParams(-1, -2))
        root.addView(sendButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(rememberButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(memoryButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(diaryButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(memorySearchButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(backupMemoryButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(restoreMemoryButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(responseView, LinearLayout.LayoutParams(-1, -2))
        root.addView(note, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFF071426.toInt())
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }
        setContentView(scroll)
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

    companion object { private const val REQUEST_MODEL_PACKAGE = 4102; private const val MAX_TRANSCRIPT_CHARS = 12000 }
}
