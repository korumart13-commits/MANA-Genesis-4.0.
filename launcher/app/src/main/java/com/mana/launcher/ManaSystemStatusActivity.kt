package com.mana.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mana.os.core.ManaEngineHealth
import com.mana.os.core.ManaResourceSnapshot
import java.io.File
import java.util.Locale

/**
 * Read-only diagnostics screen. It reports observed app-process state and never
 * changes keys, encrypted stores, permissions, model files, or system settings.
 */
class ManaSystemStatusActivity : Activity() {
    private val backgroundColor = Color.rgb(4, 7, 14)
    private val panelColor = Color.rgb(10, 22, 42)
    private val primaryText = Color.rgb(238, 246, 255)
    private val secondaryText = Color.rgb(139, 163, 190)
    private val accent = Color.rgb(105, 198, 255)
    private lateinit var rows: LinearLayout
    private var report: String = ""
    private val recoveryStore: ManaRecoverySnapshotStore
        get() = ManaRecoverySnapshotStore(
            File(filesDir, "mana"),
            File(filesDir, "mana-recovery")
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(18))
            setBackgroundColor(backgroundColor)
        }
        root.addView(text("MANA • СОСТОЯНИЕ СИСТЕМЫ", 21, primaryText, true))
        root.addView(text("Диагностика только для чтения. Ничего не ремонтирует и не изменяет автоматически.", 12, secondaryText, false).apply {
            setPadding(0, dp(7), 0, dp(14))
        })
        val scroll = ScrollView(this)
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rows)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
        controls.addView(button("Обновить") { refreshReport() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(button("Копировать отчёт") { copyReport() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(controls)
        root.addView(button("Создать контрольную точку MANA") { createRecoverySnapshot() },
            LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(button("Подготовить откат к последней точке") { confirmRollback() },
            LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(text(
            "Откат возвращает только зашифрованные данные MANA. Прошивку, Android и разделы телефона он не меняет. Применение выполняется при следующем холодном запуске приложения.",
            11, secondaryText, false
        ).apply { setPadding(0, dp(4), 0, dp(10)) })
        root.addView(button("Назад") { finish() }, LinearLayout.LayoutParams(-1, dp(44)))
        setContentView(root)
        refreshReport()
    }

    private fun refreshReport() {
        rows.removeAllViews()
        val runtime = ManaEngineProcessOwner.engineRuntime()
        val health: ManaEngineHealth? = runCatching { runtime?.health() }.getOrNull()
        val modelReady = runCatching { ManaEngineProcessOwner.localModelRuntime()?.isReady() == true }.getOrDefault(false)
        val memoryFile = File(filesDir, "mana/memory.bin")
        val worldFile = File(filesDir, "mana/microworld.bin")
        val recoveryDir = File(filesDir, "mana/recovery")
        val recoveryFiles = recoveryDir.listFiles()?.filter { it.isFile }.orEmpty()
        val keystoreProvider = runCatching { ManaAndroidKeyProvider(); true }.getOrDefault(false)

        val entries = mutableListOf<Pair<String, String>>()
        entries += "MANA Engine" to when {
            health == null -> "Не запущен или состояние недоступно"
            health.state.name == "READY" -> "Работает"
            else -> "Ограниченный режим: ${health.state}"
        }
        entries += "Супервизор ОС" to (health?.systemPhase?.name ?: "Нет данных")
        entries += "Последняя ошибка" to (health?.lastFailure ?: "Нет зарегистрированной ошибки")
        entries += "Локальная модель" to if (modelReady) "Загружена и готова" else "Не загружена / недоступна"
        val resources: ManaResourceSnapshot? = runCatching { runtime?.readResourceSnapshot() }.getOrNull()
        if (resources != null) {
            entries += "Оперативная память" to "${formatBytes(resources.availableMemoryBytes)} свободно из ${formatBytes(resources.totalMemoryBytes)}"
            entries += "CPU" to "${resources.cpuCoreCount} доступных логических ядер"
            entries += "Батарея" to "${resources.batteryPercent}% · ${if (resources.isCharging) "заряжается" else "не заряжается"}"
            entries += "Тепловой статус" to resources.thermalSeverity.name
            entries += "Ускорители" to if (resources.supportedAccelerators.isEmpty()) {
                "GPU/NPU не подтверждены; используется CPU"
            } else {
                resources.supportedAccelerators.joinToString()
            }
        } else {
            entries += "Ресурсы устройства" to "Телеметрия пока недоступна"
        }
        entries += "Зашифрованная память" to when {
            health == null -> "Не проверена: Engine недоступен"
            else -> "Хранилище открыто; элементов памяти: ${health.activeMemoryItems}"
        }
        entries += "Файл памяти" to fileState(memoryFile)
        entries += "Microworld" to when {
            health == null -> "Не проверен: Engine недоступен"
            else -> "Доступен; ревизия ${health.microworldRevision}"
        }
        entries += "Файл Microworld" to fileState(worldFile)
        entries += "Android Keystore" to if (keystoreProvider) "Провайдер доступен; ключ проверяется при открытии хранилища" else "Провайдер недоступен"
        entries += "Копии восстановления" to if (recoveryFiles.isEmpty()) "Нет аварийных копий повреждённых файлов" else "${recoveryFiles.size} файл(ов): ${recoveryFiles.joinToString { it.name }}"
        val snapshots = runCatching { recoveryStore.listSnapshots() }.getOrDefault(emptyList())
        entries += "Контрольные точки MANA" to if (snapshots.isEmpty()) {
            "Пока нет. Создай первую точку перед дальнейшими изменениями."
        } else {
            snapshots.size.toString() + " проверенных архивов; последняя: " + snapshots.first().file.name +
                " (" + snapshots.first().fileCount + " файлов, " + formatBytes(snapshots.first().totalBytes) + ")"
        }
        entries += "Ожидающий откат" to if (File(filesDir, "mana-recovery/pending-restore.properties").isFile) {
            "Подготовлен; применится до запуска MANA Engine при следующем холодном старте."
        } else "Не запрошен"
        entries += "Устройство" to "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.SDK_INT}"
        val backlog = runCatching { ManaGenesisFirstBootService(this).readCheckpoint() }.getOrNull()
        entries += "План саморазвития" to when {
            backlog == null -> "Контрольная точка ещё не создана или недоступна"
            else -> {
                val ordered = backlog.optJSONArray("orderedWork")?.length() ?: 0
                val blocked = backlog.optJSONArray("blockedWork")?.length() ?: 0
                "Ожидают выполнения: $ordered • заблокированы до получения исходников/доказательств: $blocked"
            }
        }
        entries += "Приложение" to "MANA Genesis • диагностика приложения, не статус прошивки"

        // Universal runtime profile: generated on every audit, independent of phone brand.
        val universalProfile = runCatching { ManaUniversalDeviceProfiler.inspect(this) }.getOrNull()
        if (universalProfile != null) {
            entries += "Универсальный профиль" to "Собрано фактов: ${universalProfile.facts.size}; проверено возможностей: ${universalProfile.capabilities.size}"
            universalProfile.facts.forEach { fact ->
                entries += fact.key to "${fact.value} [${fact.status}]"
            }
            universalProfile.capabilities.forEach { capability ->
                entries += "Возможность: ${capability.id}" to "${capability.status} — ${capability.reason}"
            }
            runCatching {
                File(filesDir, "MANA_DEVICE_AUDIT.json").writeText(universalProfile.toJson(), Charsets.UTF_8)
            }
        } else {
            entries += "Универсальный профиль" to "ERROR: не удалось безопасно прочитать характеристики устройства"
        }

        report = entries.joinToString("\n") { "${it.first}: ${it.second}" }
        entries.forEach { (name, value) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(panelColor, 16)
            }
            card.addView(text(name, 12, accent, true))
            card.addView(text(value, 14, primaryText, false).apply { setPadding(0, dp(4), 0, 0) })
            rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun createRecoverySnapshot() {
        android.widget.Toast.makeText(this, "Создаю контрольную точку MANA…", android.widget.Toast.LENGTH_SHORT).show()
        Thread({
            val result = runCatching { recoveryStore.createSnapshot() }
            runOnUiThread {
                result.onSuccess { snapshot ->
                    android.widget.Toast.makeText(
                        this,
                        "Точка создана: " + snapshot.file.name + " • " + snapshot.fileCount + " файлов",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    refreshReport()
                }.onFailure { error ->
                    android.widget.Toast.makeText(
                        this,
                        "Не удалось создать точку: " + (error.message ?: error.javaClass.simpleName),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }, "MANA-Recovery-Snapshot").apply { isDaemon = true; start() }
    }

    private fun confirmRollback() {
        val snapshot = runCatching { recoveryStore.listSnapshots().firstOrNull() }.getOrNull()
        if (snapshot == null) {
            android.widget.Toast.makeText(this, "Нет проверенной точки для отката.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Подготовить откат MANA?")
            .setMessage(
                "Будет восстановлена точка " + snapshot.file.name + ". Текущие данные сначала сохранятся отдельной страховочной точкой и останутся доступными как rollback-копия.\n\n" +
                    "После подготовки полностью закрой MANA и открой её снова. Откат применяется до запуска Engine. Это не откат прошивки Android."
            )
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Подготовить откат") { _, _ ->
                Thread({
                    val result = runCatching { recoveryStore.scheduleRestore(snapshot.file) }
                    runOnUiThread {
                        result.onSuccess {
                            android.widget.Toast.makeText(
                                this,
                                "Откат подготовлен. Полностью закрой MANA и запусти её снова.",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            refreshReport()
                        }.onFailure { error ->
                            android.widget.Toast.makeText(
                                this,
                                "Откат не подготовлен: " + (error.message ?: error.javaClass.simpleName),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }, "MANA-Recovery-Prepare").apply { isDaemon = true; start() }
            }
            .show()
    }

    private fun formatBytes(bytes: Long): String {
        val mebibyte = 1024.0 * 1024.0
        val gibibyte = mebibyte * 1024.0
        return when {
            bytes >= gibibyte -> String.format(Locale.ROOT, "%.2f ГиБ", bytes / gibibyte)
            else -> String.format(Locale.ROOT, "%.0f МиБ", bytes / mebibyte)
        }
    }

    private fun fileState(file: File): String = when {
        !file.exists() -> "Пока не создан"
        !file.isFile -> "Необычный тип объекта"
        else -> "Есть • ${file.length()} байт"
    }

    private fun copyReport() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MANA system status", report))
        android.widget.Toast.makeText(this, "Отчёт скопирован", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun button(value: String, run: () -> Unit) = TextView(this).apply {
        text = value
        gravity = Gravity.CENTER
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(accent)
        setOnClickListener { run() }
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.rgb(22, 57, 94))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
