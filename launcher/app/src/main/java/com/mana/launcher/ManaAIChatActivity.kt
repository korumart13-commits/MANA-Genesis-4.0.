package com.mana.launcher

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlin.coroutines.coroutineContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Chat-first entry point for the first MANA AI application stage.
 * It deliberately does not render the launcher dashboard or the 3D avatar.
 */
class ManaAIChatActivity : Activity() {
    private val backgroundColor = Color.rgb(7, 20, 38)
    private val surfaceColor = Color.rgb(16, 43, 80)
    private val accentColor = Color.rgb(84, 200, 245)
    private val userBubbleColor = Color.rgb(23, 101, 168)
    private val textColor = Color.rgb(234, 244, 255)
    private val mutedColor = Color.rgb(153, 183, 210)

    private lateinit var messageColumn: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var composer: EditText
    private lateinit var statusText: TextView
    private lateinit var sendButton: Button
    private lateinit var tts: TextToSpeech

    @Volatile private var engineBinder: ManaEngineService.LocalBinder? = null
    @Volatile private var localRuntime: LocalModelRuntime? = null
    private var bound = false
    private val requestInFlight = AtomicBoolean(false)
    private val modelInstallInFlight = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private val activeChatJob = java.util.concurrent.atomic.AtomicReference<Job?>(null)
    private var pendingAttachmentText: String? = null
    private var pendingAttachmentName: String? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            engineBinder = service as? ManaEngineService.LocalBinder
            localRuntime = engineBinder?.localModelRuntime()
            updateEngineStatus()
            restoreSavedModelIfPresent()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            engineBinder = null
            localRuntime = null
            statusText.text = "MANA Engine переподключается…"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        buildChatUi()
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                tts.language = Locale("ru", "RU")
            }
        }
        bindManaEngine()
        showWelcomeMessage()
    }

    private fun buildChatUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(10))
            setBackgroundColor(backgroundColor)
        }
        val titleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        titleBlock.addView(TextView(this).apply {
            text = "MANA AI"
            setTextColor(textColor)
            textSize = 21f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        titleBlock.addView(TextView(this).apply {
            text = "Локальный интеллект"
            setTextColor(mutedColor)
            textSize = 12f
        })
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(headerButton("Новый чат") { clearChat() })
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        statusText = TextView(this).apply {
            text = "Подключаю MANA Engine…"
            setTextColor(accentColor)
            textSize = 12f
            setPadding(dp(18), dp(4), dp(18), dp(8))
        }
        root.addView(statusText, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(12), dp(8), dp(12), dp(12))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        messageColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView.addView(messageColumn, android.view.ViewGroup.LayoutParams(-1, -2))
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        val attachmentBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        attachmentBar.addView(compactButton("Файл") { openFilePicker() })
        attachmentBar.addView(compactButton("Модель") { openModelPicker() })
        attachmentBar.addView(compactButton("Скачать ИИ") { confirmStarterModelDownload() })
        attachmentBar.addView(compactButton("Голос") { startVoiceRecognition() })
        root.addView(attachmentBar, LinearLayout.LayoutParams(-1, -2))

        val composerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(12))
        }
        composer = EditText(this).apply {
            hint = "Спроси Ману или дай поручение…"
            setHintTextColor(mutedColor)
            setTextColor(textColor)
            textSize = 15f
            maxLines = 5
            minLines = 1
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(surfaceColor, dp(22))
            setSingleLine(false)
        }
        composerRow.addView(composer, LinearLayout.LayoutParams(0, -2, 1f))
        sendButton = Button(this).apply {
            text = "Отправить"
            isAllCaps = false
            setTextColor(backgroundColor)
            textSize = 13f
            background = rounded(accentColor, dp(18))
            setOnClickListener { if (requestInFlight.get()) cancelChatRequest() else sendMessage() }
        }
        val sendParams = LinearLayout.LayoutParams(-2, dp(48))
        sendParams.marginStart = dp(8)
        composerRow.addView(sendButton, sendParams)
        root.addView(composerRow, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
    }

    private fun bindManaEngine() {
        val intent = Intent(this, ManaEngineService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            bound = bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (error: Exception) {
            statusText.text = "Не удалось запустить MANA Engine: ${error.message}"
        }
    }

    private fun restoreSavedModelIfPresent() {
        val modelDirectory = File(filesDir, "mana-models")
        val activeName = File(modelDirectory, "selected-model.active").takeIf { it.isFile }
            ?.readText()?.trim()
        val hasSavedModel = activeName != null &&
            activeName in setOf("selected-model.gguf", "selected-model.litertlm") &&
            File(modelDirectory, activeName).isFile &&
            File(modelDirectory, "selected-model.sha256").isFile
        val binder = engineBinder ?: return
        if (!hasSavedModel || localRuntime?.isReady() == true) return

        binder.ensureSavedModelLoaded { result ->
            runOnUiThread {
                result.onSuccess { name ->
                    statusText.text = "Локальная модель готова · $name"
                }.onFailure { error ->
                    statusText.text = "Локальная модель сохранена; не удалось запустить: ${error.message}"
                }
            }
        }
    }

    private fun updateEngineStatus() {
        val runtime = localRuntime
        statusText.text = when {
            engineBinder == null -> "MANA Engine не подключён"
            runtime == null -> "MANA Engine запускается…"
            runtime.isReady() -> "Локальная модель готова · ${runtime.modelName() ?: "local"}"
            else -> "MANA Engine готов · импортируй локальную модель .gguf или .litertlm"
        }
    }

    private fun addMessage(fromUser: Boolean, text: String): View {
        val row = FrameLayout(this)
        val bubble = TextView(this).apply {
            this.text = text
            setTextColor(textColor)
            textSize = 15f
            setLineSpacing(dp(2).toFloat(), 1.05f)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = rounded(if (fromUser) userBubbleColor else surfaceColor, dp(18))
            setTextIsSelectable(true)
        }
        val width = (resources.displayMetrics.widthPixels * 0.84f).toInt()
        val params = FrameLayout.LayoutParams(width, -2).apply {
            gravity = if (fromUser) Gravity.END else Gravity.START
            bottomMargin = dp(8)
            topMargin = dp(2)
            leftMargin = dp(4)
            rightMargin = dp(4)
        }
        row.addView(bubble, params)
        messageColumn.addView(row, LinearLayout.LayoutParams(-1, -2))
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
        return row
    }

    private fun showWelcomeMessage() {
        addMessage(
            false,
            "Я MANA. Я работаю через собственный MANA Engine, локальную модель и проверяемые инструменты. Я буду планировать поручения, выполнять доступные действия и честно сообщать результат. Импортируй локальную модель через кнопку «Модель», чтобы начать диалог."
        )
    }

    private fun sendMessage() {
        val text = composer.text?.toString()?.trim().orEmpty()
        if (text.isBlank() && pendingAttachmentText.isNullOrBlank()) return
        val prompt = buildString {
            if (pendingAttachmentText != null) {
                append("Прикреплённый текстовый файл: ")
                append(pendingAttachmentName ?: "файл")
                append("\n")
                append(pendingAttachmentText)
                append("\n\n")
            }
            append(text)
        }
        if (!requestInFlight.compareAndSet(false, true)) return
        cancelRequested.set(false)
        addMessage(true, if (text.isBlank()) "Проанализируй вложенный файл." else text)
        composer.setText("")
        pendingAttachmentText = null
        pendingAttachmentName = null
        val thinking = addMessage(false, "MANA анализирует задачу…")
        val thinkingText = (thinking as FrameLayout).getChildAt(0) as TextView
        sendButton.text = "Отмена"
        sendButton.isEnabled = true
        Thread {
            try {
                val binder = checkNotNull(engineBinder) { "MANA Engine не подключён." }
                val response = runBlocking {
                    val chatJob = coroutineContext[Job]
                    activeChatJob.set(chatJob)
                    if (cancelRequested.get()) chatJob?.cancel(CancellationException("MANA chat request cancelled"))
                    try {
                        binder.think(
                            text = prompt,
                            allowCloud = false,
                            sensitive = isSensitivePrompt(prompt),
                            preferredCloudProvider = null,
                            includePersonalMemory = true,
                            memoryQuery = prompt,
                            executeActions = true,
                            principal = "owner",
                            onChunk = { chunk ->
                                if (chunk.isNotEmpty()) runOnUiThread {
                                    if (thinkingText.text == "MANA анализирует задачу…") thinkingText.text = ""
                                    thinkingText.append(chunk)
                                    scrollView.fullScroll(View.FOCUS_DOWN)
                                }
                            }
                        )
                    } finally {
                        activeChatJob.compareAndSet(chatJob, null)
                    }
                }
                runOnUiThread {
                    messageColumn.removeView(thinking)
                    addMessage(false, response.text)
                    response.neuralMeshReport?.let { mesh ->
                        addMessage(
                            false,
                            "MANA Neural Mesh · коллективное мышление: ${mesh.successfulClones} копии завершили анализ" +
                                if (mesh.failedClones > 0) " · ошибок копий: ${mesh.failedClones}" else ""
                        )
                    }
                    response.taskReport?.let { report ->
                        val status = if (report.completed) "Поручение выполнено" else "Поручение выполнено не полностью"
                        addMessage(false, "$status · шагов: ${report.results.size}${report.failure?.let { "\nПричина: $it" } ?: ""}")
                    }
                    if (response.text.isNotBlank()) speak(response.text)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    messageColumn.removeView(thinking)
                    if (error is CancellationException || cancelRequested.get()) {
                        addMessage(false, "Запрос отменён.")
                    } else {
                        addMessage(false, "Не удалось выполнить запрос: ${error.message}")
                    }
                }
            } finally {
                requestInFlight.set(false)
                cancelRequested.set(false)
                activeChatJob.set(null)
                runOnUiThread {
                    sendButton.text = "Отправить"
                    sendButton.isEnabled = true
                    composer.requestFocus()
                }
            }
        }.start()
    }

    private fun cancelChatRequest() {
        cancelRequested.set(true)
        activeChatJob.get()?.cancel(CancellationException("MANA chat request cancelled"))
        sendButton.isEnabled = false
        statusText.text = "Останавливаю генерацию…"
    }

    private fun isSensitivePrompt(text: String): Boolean {
        val value = text.lowercase(Locale.ROOT)
        return listOf("пароль", "api key", "api-ключ", "номер карты", "паспорт", "личные данные", "секретный ключ")
            .any(value::contains)
    }

    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "text/plain", "text/markdown", "text/csv", "application/json",
                "application/xml", "text/xml", "text/html"
            ))
        }
        startActivityForResult(intent, REQUEST_ATTACHMENT)
    }

        private fun openModelPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/x-gguf"))
        }
        startActivityForResult(intent, REQUEST_MODEL)
    }

    private fun confirmStarterModelDownload() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Установить локальный интеллект?")
            .setMessage(
                "MANA загрузит Qwen2.5-1.5B Instruct Q4_K_M с официального Hugging Face. " +
                    "Размер около 1,12 ГБ. Нужен Wi‑Fi или безлимитный интернет и не менее 1,4 ГБ свободного места; перед записью приложение уточнит точный объём. " +
                    "Модель работает локально через llama.cpp, без облачных сервисов. " +
                    "Лицензия модели — Apache 2.0. Загрузка начнётся только после твоего подтверждения."
            )
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Скачать") { _, _ -> downloadStarterModel() }
            .show()
    }

    private fun downloadStarterModel() {
        if (!modelInstallInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Установка модели уже выполняется.", Toast.LENGTH_SHORT).show()
            return
        }
        statusText.text = "Подготавливаю загрузку локальной модели…"
        val directory = File(filesDir, "mana-models")
        val downloader = ManaStarterModelDownloader(directory)
        val lastPercent = java.util.concurrent.atomic.AtomicInteger(-1)
        try {
            downloader.download(
                onProgress = { received, total ->
                    val percent = ((received * 100L) / total).toInt().coerceIn(0, 100)
                    if (lastPercent.getAndSet(percent) != percent) {
                        runOnUiThread {
                            statusText.text = "Загружаю локальную модель · $percent%"
                        }
                    }
                },
                callback = { result ->
                    runOnUiThread {
                        result.fold(
                            onSuccess = { model ->
                                statusText.text = "Проверяю модель и запускаю llama.cpp…"
                                val binder = engineBinder
                                if (binder == null) {
                                    statusText.text = "Модель сохранена; MANA Engine подключится и загрузит её при запуске."
                                    modelInstallInFlight.set(false)
                                } else {
                                    try {
                                        binder.ensureSavedModelLoaded { loaded ->
                                            runOnUiThread {
                                                try {
                                                    loaded.onSuccess { name ->
                                                        statusText.text = "Локальная модель готова · $name"
                                                        addMessage(
                                                            false,
                                                            "Локальная модель Qwen установлена и загружена. " +
                                                                "Теперь базовая генерация работает непосредственно на устройстве."
                                                        )
                                                    }.onFailure { error ->
                                                        statusText.text = "Модель скачана, но не запустилась"
                                                        addMessage(false, "Не удалось запустить локальную модель: ${error.message}")
                                                    }
                                                } finally {
                                                    modelInstallInFlight.set(false)
                                                }
                                            }
                                        }
                                    } catch (error: Exception) {
                                        statusText.text = "Модель скачана, но не запустилась"
                                        addMessage(false, "Не удалось запустить локальную модель: ${error.message}")
                                        modelInstallInFlight.set(false)
                                    }
                                }
                            },
                            onFailure = { error ->
                                statusText.text = "Не удалось загрузить локальную модель"
                                Toast.makeText(
                                    this,
                                    "Ошибка загрузки модели: ${error.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                                modelInstallInFlight.set(false)
                            }
                        )
                    }
                }
            )
        } catch (error: Exception) {
            modelInstallInFlight.set(false)
            statusText.text = "Не удалось начать загрузку модели: ${error.message}"
        }
    }

    private fun openDisplayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()

    private fun readTextAttachment(uri: Uri) {
        try {
            val name = openDisplayName(uri)
            val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            require(extension in TEXT_EXTENSIONS) {
                "Сейчас локальное вложение принимает текстовые документы и исходный код. PDF, DOCX и изображения подключим отдельными анализаторами."
            }
            val content = contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Не удалось открыть вложение." }
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_ATTACHMENT_BYTES) { "Файл слишком большой для текстового вложения (лимит 256 КБ)." }
                    buffer.write(chunk, 0, read)
                }
                buffer.toString(Charsets.UTF_8.name())
            }
            pendingAttachmentText = content
            pendingAttachmentName = name
            statusText.text = "Прикреплён файл: $name"
            Toast.makeText(this, "Файл прикреплён к следующему запросу.", Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(this, "Не удалось прочитать файл: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importLocalModel(uri: Uri) {
        if (!modelInstallInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Установка модели уже выполняется.", Toast.LENGTH_SHORT).show()
            return
        }
        statusText.text = "Импортирую локальную модель…"
        Thread {
            try {
                val sourceName = openDisplayName(uri)
                val extension = sourceName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                require(extension == "gguf" || extension == "litertlm") {
                    "Поддерживаются только .gguf и .litertlm."
                }
                val directory = File(filesDir, "mana-models").apply { mkdirs() }
                val target = File(directory, "selected-model.$extension")
                val temp = File.createTempFile("mana-model-", ".part", directory)
                try {
                    val freeBytes = directory.usableSpace
                    require(freeBytes > 256L * 1024L * 1024L) { "Оставь не менее 256 МБ свободного места." }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    contentResolver.openInputStream(uri).use { stream ->
                        requireNotNull(stream) { "Не удалось открыть модель." }
                        DigestInputStream(BufferedInputStream(stream), digest).use { input ->
                            FileOutputStream(temp).use { raw ->
                                BufferedOutputStream(raw).use { output ->
                                    val buffer = ByteArray(1024 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        copied += read
                                        require(copied + 256L * 1024L * 1024L <= freeBytes) { "Недостаточно места для модели и резерва." }
                                        require(copied <= MAX_MODEL_BYTES) { "Модель превышает безопасный лимит 16 ГБ." }
                                        output.write(buffer, 0, read)
                                    }
                                    output.flush()
                                    raw.fd.sync()
                                }
                            }
                        }
                    }
                    require(copied > 0) { "Файл модели пуст." }
                    val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                    try {
                        java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                        java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    }
                    File(directory, "selected-model.sha256").writeText("$hash  ${target.name}\n")
                    File(directory, "selected-model.active").writeText(target.name)
                } finally {
                    if (temp.exists()) temp.delete()
                }
                runOnUiThread {
                    val binder = engineBinder
                    if (binder == null) {
                        statusText.text = "Модель сохранена; MANA Engine подключится и загрузит её при запуске."
                        modelInstallInFlight.set(false)
                        return@runOnUiThread
                    }
                    statusText.text = "Проверяю модель и запускаю локальный движок…"
                    try {
                        binder.ensureSavedModelLoaded { result ->
                            runOnUiThread {
                                try {
                                    result.onSuccess { name ->
                                        statusText.text = "Локальная модель готова · $name"
                                        addMessage(false, "Локальная модель загружена. Я готова к работе без облака.")
                                    }.onFailure { error ->
                                        statusText.text = "Ошибка загрузки модели"
                                        addMessage(false, "Не удалось запустить локальную модель: ${error.message}")
                                    }
                                } finally {
                                    modelInstallInFlight.set(false)
                                }
                            }
                        }
                    } catch (error: Exception) {
                        statusText.text = "Ошибка загрузки модели: ${error.message}"
                        modelInstallInFlight.set(false)
                    }
                }
            } catch (error: Exception) {
                runOnUiThread { statusText.text = "Ошибка импорта модели: ${error.message}" }
                modelInstallInFlight.set(false)
            }
        }.start()
    }

    private fun startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "На устройстве нет доступного распознавания речи.", Toast.LENGTH_LONG).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори, я слушаю")
        }
        try {
            startActivityForResult(intent, REQUEST_VOICE)
        } catch (error: Exception) {
            Toast.makeText(this, "Не удалось запустить голосовой ввод: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_AUDIO && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceRecognition()
        } else if (requestCode == REQUEST_AUDIO) {
            Toast.makeText(this, "Для голосового ввода нужен доступ к микрофону.", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Use Activity Result APIs in a future UI cleanup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data
        when (requestCode) {
            REQUEST_VOICE -> {
                val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    composer.setText(text)
                    composer.setSelection(composer.text.length)
                }
            }
            REQUEST_ATTACHMENT -> if (uri != null) readTextAttachment(uri)
            REQUEST_MODEL -> if (uri != null) importLocalModel(uri)
        }
    }

    private fun speak(text: String) {
        if (::tts.isInitialized) tts.speak(text.take(4_000), TextToSpeech.QUEUE_FLUSH, null, "mana-answer")
    }

    private fun clearChat() {
        messageColumn.removeAllViews()
        pendingAttachmentText = null
        pendingAttachmentName = null
        showWelcomeMessage()
    }

    private fun headerButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setTextColor(accentColor)
        background = rounded(surfaceColor, dp(16))
        setOnClickListener { onClick() }
    }

    private fun compactButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f
        setTextColor(textColor)
        background = rounded(surfaceColor, dp(16))
        setOnClickListener { onClick() }
        val params = LinearLayout.LayoutParams(-2, dp(38))
        params.marginEnd = dp(6)
        layoutParams = params
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (bound) unbindService(serviceConnection)
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }

    private companion object {
        const val REQUEST_ATTACHMENT = 4101
        const val REQUEST_MODEL = 4102
        const val REQUEST_VOICE = 4103
        const val REQUEST_AUDIO = 4104
        const val MAX_ATTACHMENT_BYTES = 256 * 1024
        const val MAX_MODEL_BYTES = 16L * 1024L * 1024L * 1024L
        val TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "html", "yaml", "yml", "kt", "java", "py", "js", "ts", "log")
    }
}
