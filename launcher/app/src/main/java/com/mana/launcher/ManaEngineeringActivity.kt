package com.mana.launcher

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.mana.brain.EngineeringSourceFile
import com.mana.brain.EngineeringTask
import com.mana.brain.EngineeringPatchPolicy
import com.mana.brain.ManaEngineeringCopilot
import kotlinx.coroutines.launch

/** Owner-controlled GPT engineering workspace. It proposes diffs; it never applies them. */
class ManaEngineeringActivity : ComponentActivity() {
    private lateinit var provider: ManaBrainEngineeringProvider
    private lateinit var github: ManaGitHubActionsConnector
    private lateinit var repositoryPaths: EditText
    private lateinit var objective: EditText
    private lateinit var status: TextView
    private lateinit var sourceSummary: TextView
    private lateinit var result: TextView
    private var selectedFiles: List<EngineeringSourceFile> = emptyList()
    private var repositoryHeadSha: String? = null

    private val sourcePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> loadSelectedSources(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        provider = ManaBrainEngineeringProvider()
        github = ManaGitHubActionsConnector(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(text("MANA Engineering Lab", 23, 0xFFFFFFFF.toInt(), true))
        root.addView(text(
            "Инженерный запрос идёт через центральный MANA Brain: сначала локальная LiteRT-LM модель; если она недоступна, облачный резерв может использоваться только после отдельного подтверждения. Результат — diff для проверки, без автоматического изменения проекта.",
            12, 0xFF9CB6D4.toInt()
        ))
        status = text("Провайдер: ${provider.statusLabel()} • ${if (provider.isAvailable()) "готов" else "не настроен"}", 12, 0xFF69C6FF.toInt())
        root.addView(status)
        objective = EditText(this).apply {
            hint = "Что нужно разработать или исправить в MANA?"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9CB6D4.toInt())
            minLines = 3
            maxLines = 6
        }
        root.addView(objective, LinearLayout.LayoutParams(-1, -2))
        root.addView(button("Выбрать исходные файлы") {
            sourcePicker.launch(arrayOf("text/*", "application/json", "application/xml"))
        })
        repositoryPaths = EditText(this).apply {
            hint = "До 10 путей файлов GitHub. MANA автоматически добавит master-файл и completeness guard."
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9CB6D4.toInt())
            minLines = 2
            maxLines = 5
        }
        root.addView(repositoryPaths, LinearLayout.LayoutParams(-1, -2))
        root.addView(button("Применить пути GitHub к выбранным файлам") { applyRepositoryPaths() })
        root.addView(button("Загрузить точные исходники из GitHub") { loadRepositorySources() })
        sourceSummary = text("Укажи путь исходника в GitHub и загрузи точную версию ветки.", 12, 0xFF9CB6D4.toInt())
        root.addView(sourceSummary)
        root.addView(button("Подключить GitHub Actions") { configureGitHub() })
        root.addView(button("Отключить GitHub и удалить токен") {
            AlertDialog.Builder(this)
                .setTitle("Удалить GitHub token?")
                .setMessage("Зашифрованный токен и ключ Android Keystore будут удалены с этого устройства.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить") { _, _ ->
                    try { github.removeCredentials(); status.text = "GitHub token удалён." }
                    catch (error: Exception) { status.text = error.message ?: "Не удалось удалить токен." }
                }.show()
        })
        root.addView(button("Запустить CI и автоисправление (до 2 повторов)") { confirmAndRunEngineeringLoop() })
        root.addView(button("Попросить GPT подготовить патч") { confirmAndGenerate() })
        root.addView(button("Обновить статус облачного провайдера") {
            status.text = "Провайдер: ${provider.statusLabel()} • ${if (provider.isAvailable()) "готов" else "не настроен"}"
        })
        root.addView(text("Предложение MANA", 18, 0xFFFFFFFF.toInt(), true))
        result = text("Здесь появятся описание, diff, тест-план и риски.", 12, 0xFFEAF4FF.toInt())
        root.addView(ScrollView(this).apply {
            addView(result)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        })
        root.addView(button("Скопировать предложение") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("MANA engineering proposal", result.text))
            status.text = "Предложение скопировано. Оно ещё не применено."
        })
        setContentView(root)
    }



    private fun currentEngineeringTarget(): ManaEngineeringTarget =
        ManaEngineeringTargetFactory.from(
            ManaDeviceIdentity(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                device = Build.DEVICE.orEmpty(),
                product = Build.PRODUCT.orEmpty(),
                fingerprint = Build.FINGERPRINT.orEmpty(),
                apiLevel = Build.VERSION.SDK_INT
            ),
            Build.VERSION.RELEASE
        )

    private fun applyRepositoryPaths() {
        if (selectedFiles.isEmpty()) { status.text = "Сначала выбери файлы."; return }
        val paths = repositoryPaths.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
        val required = EngineeringPatchPolicy.REQUIRED_REVIEW_CONTEXT_PATHS.toSet()
        val fixedContext = selectedFiles.filter { it.path in required }
        val editableFiles = selectedFiles.filterNot { it.path in required }
        if (paths.size != editableFiles.size) {
            status.text = "Укажи ровно ${editableFiles.size} путей — по одному на каждый выбранный исходник."
            return
        }
        try {
            selectedFiles = fixedContext + editableFiles.mapIndexed { index, file -> file.copy(path = paths[index]) }
            repositoryHeadSha = null
            sourceSummary.text = "Подготовлено для GitHub:\n" + selectedFiles.joinToString("\n") { it.path }
            status.text = "Пути применены. Они будут проверены политикой MANA перед отправкой."
        } catch (error: Exception) { status.text = error.message ?: "Недопустимый путь." }
    }

    private fun loadRepositorySources() {
        if (!github.isConfigured()) { status.text = "Сначала подключи GitHub Actions."; return }
        val required = EngineeringPatchPolicy.REQUIRED_REVIEW_CONTEXT_PATHS.toSet()
        val typedPaths = repositoryPaths.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
        val userPaths = typedPaths.ifEmpty { selectedFiles.map { it.path }.filterNot { it in required } }
        val paths = try {
            EngineeringPatchPolicy.withRequiredReviewContext(userPaths)
        } catch (error: Exception) {
            status.text = error.message ?: "Проверь список путей GitHub."
            return
        }
        status.text = "MANA загружает master-файл, completeness guard и выбранные исходники из одного SHA ветки GitHub…"
        lifecycleScope.launch {
            try {
                val snapshot = github.fetchRepositorySources(paths)
                selectedFiles = snapshot.files
                repositoryHeadSha = snapshot.headSha
                sourceSummary.text = "Загружено непосредственно из GitHub (${snapshot.files.size} файлов).\nБазовый commit: ${snapshot.headSha}\n" + snapshot.files.joinToString("\n") { it.path }
                status.text = "Исходники синхронизированы с точным commit. Теперь можно запросить патч и запустить CI."
            } catch (error: Exception) {
                repositoryHeadSha = null
                status.text = "Не удалось получить исходники GitHub: ${error.message}"
            }
        }
    }

    private fun configureGitHub() {
        val input = EditText(this).apply {
            hint = "Fine-grained GitHub token (Actions: read/write; Contents: read)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Подключить GitHub Actions")
            .setMessage("Создай fine-grained token только для репозитория ${ManaGitHubActionsConnector.REPOSITORY}. Дай Actions: read/write и Contents: read. Токен будет зашифрован Android Keystore и не попадёт в исходники или CI-логи.")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                try {
                    github.configure(input.text.toString())
                    status.text = "GitHub Actions подключён. Токен хранится в Android Keystore-backed vault."
                    input.setText("")
                } catch (error: Exception) { status.text = error.message ?: "Не удалось сохранить токен." }
            }.show()
    }

    private fun confirmAndRunEngineeringLoop() {
        val goal = objective.text.toString().trim()
        if (goal.isBlank() || selectedFiles.isEmpty()) { status.text = "Нужны описание задачи и выбранные исходники."; return }
        if (repositoryHeadSha == null || !EngineeringPatchPolicy.hasRequiredReviewContext(selectedFiles.map { it.path })) {
            status.text = "Сначала загрузи точный GitHub-снимок с master-файлом и completeness guard."
            return
        }
        if (!github.isConfigured()) { status.text = "Сначала подключи GitHub Actions."; return }
        if (!provider.isAvailable()) { status.text = "Запусти MANA Engine и загрузи локальную модель либо включи разрешённый облачный резерв."; return }
        val target = currentEngineeringTarget()
        val task = EngineeringTask(
            id = "mana-auto-${System.currentTimeMillis()}",
            objective = goal,
            targetDevice = target.device,
            targetBuild = target.build,
            sourceFiles = selectedFiles,
            ownerApprovedContext = true,
            allowCloud = true
        )
        AlertDialog.Builder(this)
            .setTitle("Разрешить инженерный цикл MANA?")
            .setMessage("MANA Brain сначала использует локальную LiteRT-LM модель. Если она недоступна, может использовать настроенный облачный резерв; это разрешение действует только на этот цикл. Brain предложит diff, запустит GitHub Actions и прочитает логи при ошибке. Разрешено не более 2 автоматических повторов (3 запуска CI всего). Изменения выполняются только во временном CI checkout: без commit, merge, установки APK или прошивки. Облачный запрос может тарифицироваться.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Разрешить один цикл") { _, _ ->
                status.text = "MANA получает SHA ветки и запускает проверку…"
                lifecycleScope.launch {
                    try {
                        val outcome = github.run(provider, task, maxRepairAttempts = 2, expectedHeadSha = repositoryHeadSha)
                        result.text = buildString {
                            appendLine(if (outcome.succeeded) "CI: SUCCESS" else "CI: NOT PASSED")
                            appendLine("Запусков: ${outcome.attempts.size} / максимум 3")
                            outcome.attempts.forEach { attempt ->
                                appendLine("\nПопытка ${attempt.attempt}: ${attempt.run.conclusion ?: attempt.run.status}")
                                appendLine(attempt.patchSummary)
                                appendLine(attempt.run.htmlUrl)
                                attempt.failureLogExcerpt?.let { appendLine("Логи ошибки:\n" + it) }
                            }
                            appendLine("\nПатчи не были закоммичены или установлены. CI проверял их в одноразовой среде.")
                        }
                        status.text = if (outcome.succeeded) "GitHub Actions успешно проверил кандидат. Никаких изменений в ветку не записано." else "Автоисправление остановлено после ограниченного числа попыток. Требуется разбор отчёта."
                    } catch (error: Exception) {
                        status.text = "Инженерный цикл не выполнен: ${error.message}"
                        result.text = "Нет подтверждённого успешного результата. Проверь права GitHub token, сеть и состояние workflow."
                    }
                }
            }.show()
    }

    private fun loadSelectedSources(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size > EngineeringPatchPolicy.MAX_FILES - EngineeringPatchPolicy.REQUIRED_REVIEW_CONTEXT_PATHS.size) {
            status.text = "Можно выбрать не более 10 исходников: master-файл и completeness guard добавляются автоматически."
            return
        }
        try {
            val loaded = uris.map { uri ->
                val name = queryDisplayName(uri).orEmpty()
                val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .take(100).ifBlank { "source.txt" }
                val content = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    val out = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        val count = it.read(buffer)
                        if (count < 0) break
                        require(out.length + count <= EngineeringSourceFile.MAX_FILE_CHARS) {
                            "Файл $safeName превышает лимит 48 КБ."
                        }
                        out.append(buffer, 0, count)
                    }
                    out.toString()
                } ?: error("Не удалось прочитать $safeName.")
                EngineeringSourceFile("docs/owner-context/$safeName", content)
            }
            selectedFiles = loaded
            repositoryHeadSha = null
            sourceSummary.text = "Выбрано файлов: ${loaded.size}\n" + loaded.joinToString("\n") { it.path }
            status.text = "Файлы прочитаны локально. Отправка ещё не выполнялась."
        } catch (error: Exception) {
            selectedFiles = emptyList()
            sourceSummary.text = "Не удалось подготовить файлы."
            status.text = error.message ?: "Ошибка чтения исходников."
        }
    }

    private fun confirmAndGenerate() {
        val goal = objective.text.toString().trim()
        if (goal.isBlank()) { status.text = "Сначала опиши задачу."; return }
        if (repositoryHeadSha == null || !EngineeringPatchPolicy.hasRequiredReviewContext(selectedFiles.map { it.path })) {
            status.text = "Сначала загрузи точный GitHub-снимок: MANA автоматически добавит master-файл и completeness guard."
            return
        }
        if (!provider.isAvailable()) {
            status.text = "Запусти MANA Engine и загрузи локальную модель либо настрой разрешённый облачный резерв."
            return
        }
        val names = selectedFiles.joinToString("\n") { it.path }
        AlertDialog.Builder(this)
            .setTitle("Разрешить отправку исходников?")
            .setMessage(
                "Маршрут MANA Brain: ${provider.statusLabel()}\nМодель: ${provider.modelLabel()}\n\nЗадача: $goal\n\nФайлы:\n$names\n\nЛокальная модель имеет приоритет. Если она недоступна, содержимое файлов может быть отправлено настроенному облачному резерву после этого подтверждения. Возможна тарификация. MANA получит только предложение diff; оно не будет автоматически применено."
            )
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Разрешить один запрос") { _, _ -> generateProposal(goal) }
            .show()
    }

    private fun generateProposal(goal: String) {
        status.text = "MANA отправляет подтверждённый инженерный запрос…"
        result.text = "Ожидание ответа провайдера."
        lifecycleScope.launch {
            try {
                val target = currentEngineeringTarget()
                val task = EngineeringTask(
                    id = "owner-${System.currentTimeMillis()}",
                    objective = goal,
                    targetDevice = target.device,
                    targetBuild = target.build,
                    sourceFiles = selectedFiles,
                    ownerApprovedContext = true,
                    allowCloud = true
                )
                val proposal = ManaEngineeringCopilot(provider).propose(task)
                result.text = buildString {
                    appendLine("СТАТУС: ${proposal.status}")
                    appendLine("ПРОВАЙДЕР: ${proposal.providerId}")
                    appendLine("ОПИСАНИЕ:")
                    appendLine(proposal.summary)
                    appendLine("\nИЗМЕНЯЕМЫЕ ПУТИ:")
                    proposal.changedPaths.forEach { appendLine(it) }
                    appendLine("\nТЕСТ-ПЛАН:")
                    proposal.testPlan.forEach { appendLine("• $it") }
                    appendLine("\nРИСКИ:")
                    proposal.riskNotes.forEach { appendLine("• $it") }
                    appendLine("\nDIFF:")
                    appendLine(proposal.unifiedDiff)
                    appendLine("\nЭто предложение. Код не изменён и не запускался.")
                }
                status.text = "Предложение готово к ручной проверке. Автоматического применения нет."
            } catch (error: Exception) {
                status.text = "Инженерный запрос не выполнен: ${error.message}"
                result.text = "Нет принятого предложения. Повтори после проверки настроек."
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) return cursor.getString(index)
                }
            }
        return uri.lastPathSegment
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(7), 0, dp(7))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
