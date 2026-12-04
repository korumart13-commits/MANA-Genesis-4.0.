package com.mana.launcher

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import android.app.role.RoleManager
import android.speech.SpeechRecognizer

/** Owner-triggered diagnostic preview, export and Android Sharesheet handoff. */
class ManaDiagnosticsActivity : Activity() {
    private lateinit var report: ManaDiagnosticReport
    private lateinit var preview: TextView
    private val bg = 0xFF071426.toInt()
    private val fg = 0xFFEAF4FF.toInt()
    private val accent = 0xFF54C8F5.toInt()
    @Volatile private var localInferenceProbePassed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = collectReport()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(bg)
        }
        root.addView(TextView(this).apply {
            text = "MANA • ДИАГНОСТИКА"
            textSize = 23f
            setTextColor(accent)
        })
        root.addView(TextView(this).apply {
            text = "Проверь отчёт перед отправкой. Секреты и личные данные исключаются."
            textSize = 14f
            setTextColor(fg)
            setPadding(0, 12, 0, 16)
        })
        preview = TextView(this).apply {
            text = report.toMarkdown()
            textSize = 13f
            setTextColor(fg)
            setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(preview) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button("Проверить локальный ИИ") { runLocalInferenceProbe() })
        root.addView(button("MANA Shield") { startActivity(Intent(this, ManaShieldActivity::class.java)) })
        root.addView(button("Game Intelligence") { startActivity(Intent(this, ManaGameIntelligenceActivity::class.java)) })
        root.addView(button("Центр восстановления") { startActivity(Intent(this, ManaRecoveryHubActivity::class.java)) })
        root.addView(button("Обновление MANA") { startActivity(Intent(this, ManaAppUpdateActivity::class.java)) })
        root.addView(button("Экспортировать JSON") { exportJson() })
        root.addView(button("Поделиться с ChatGPT") { shareReport() })
        root.addView(button("Обновить проверку") {
            report = collectReport()
            preview.text = report.toMarkdown()
        })
        setContentView(root)
    }

    private fun button(title: String, click: () -> Unit) = Button(this).apply {
        text = title
        setTextColor(fg)
        setOnClickListener { click() }
    }

    @Suppress("DEPRECATION")
    private fun collectReport(): ManaDiagnosticReport {
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        val version = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode.toString()
            else packageInfo.versionCode.toString()
        val permissionNames = listOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.POST_NOTIFICATIONS,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.BLUETOOTH_CONNECT
        )
        val permissions = permissionNames.associate { permission ->
            val state = if ((Build.VERSION.SDK_INT < 31 &&
                permission == android.Manifest.permission.BLUETOOTH_CONNECT) ||
                (Build.VERSION.SDK_INT < 33 &&
                permission == android.Manifest.permission.POST_NOTIFICATIONS)) {
                "NOT_APPLICABLE"
            } else if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
                "GRANTED"
            } else "NOT_GRANTED_OR_NOT_REQUESTED"
            permission.substringAfterLast('.') to state
        }
        val engineRunning = runCatching { ManaEngineProcessOwner.isRunning() }.getOrDefault(false)
        val memoryReady = runCatching { ManaEngineProcessOwner.memoryService() != null }.getOrDefault(false)
        val activeModel = runCatching { ManaGgufModelStore(this).activeModel() }.getOrNull()
        val voiceAssetReady = runCatching {
            assets.list("mana_voice").orEmpty().contains("ru_RU-irina-medium.onnx")
        }.getOrDefault(false)
        val avatarNames = listOf(
            "mana_avatar_genesis.gltf",
            "mana_avatar_genesis_no_accessory.gltf",
            "mana_avatar_genesis_casual.gltf",
            "mana_avatar_genesis_casual_no_accessory.gltf",
            "mana_avatar_genesis_evening.gltf",
            "mana_avatar_genesis_evening_no_accessory.gltf"
        )
        val avatarAssetsReady = avatarNames.all(::assetExists)
        val minecraftAssetReady = assetExists("mana_minecraft/MANA_Companion_BP.mcpack")
        val baseSupported = ManaAndroidBaseSupport.isSupported(Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS)
        val gameUsageAccess = runCatching { ManaGameSessionMonitor(this).hasUsageAccess() }.getOrDefault(false)
        val roleManager = if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java) else null
        val assistantRoleHeld = roleManager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
        val homeRoleHeld = roleManager?.isRoleHeld(RoleManager.ROLE_HOME) == true
        val callRoleHeld = roleManager?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
        val bluetoothPermissionGranted = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val bluetoothAdapter = runCatching { getSystemService(BluetoothManager::class.java)?.adapter }.getOrNull()
        val pairedBluetoothCount = if (bluetoothPermissionGranted) {
            runCatching { bluetoothAdapter?.bondedDevices?.size }.getOrNull()
        } else null
        val onDeviceSpeechAvailable = Build.VERSION.SDK_INT >= 31 &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)
        val modules = listOf(
            ManaDiagnosticModule(
                "mana_brain",
                if (engineRunning) "PARTIAL" else "NEEDS_DEVICE_TEST",
                if (engineRunning) "MANA Engine foreground service reports READY in this app process; provider inference is checked separately."
                else "MANA Engine is not currently reporting READY in this process."
            ),
            ManaDiagnosticModule(
                "local_model_runtime",
                when {
                    localInferenceProbePassed -> "IMPLEMENTED"
                    activeModel != null -> "NEEDS_DEVICE_TEST"
                    else -> "PARTIAL"
                },
                when {
                    localInferenceProbePassed -> "A non-empty local GGUF response was observed by the manual diagnostic probe in this activity session."
                    activeModel != null -> "GGUF metadata/file exists (${activeModel.bytes} bytes); actual generation has not yet been verified in this diagnostic session."
                    else -> "No active GGUF is configured. MANA Engine Core still works; import/download a model to enable local generation."
                }
            ),
            ManaDiagnosticModule(
                "encrypted_memory",
                if (memoryReady) "PARTIAL" else "NEEDS_DEVICE_TEST",
                if (memoryReady) "MANA Engine exposes the encrypted memory service; full write/read/restore test is not run by this report."
                else "The encrypted memory service is not currently available from the Engine process."
            ),
            ManaDiagnosticModule(
                "voice_tts",
                if (voiceAssetReady) "PARTIAL" else "NOT_IMPLEMENTED",
                if (voiceAssetReady) "Bundled offline Russian Piper model assets are present; synthesis quality and playback are not measured here."
                else "Bundled offline Russian voice model assets were not found."
            ),
            ManaDiagnosticModule(
                "speech_input",
                if (onDeviceSpeechAvailable) "PARTIAL" else "BLOCKED",
                if (onDeviceSpeechAvailable) "Android reports an on-device SpeechRecognizer service. Installed Russian language support still needs a real recognition test."
                else "On-device SpeechRecognizer is unavailable on this device/API; the system online recognizer is a separate consent-based fallback."
            ),
            ManaDiagnosticModule(
                "avatar",
                if (avatarAssetsReady) "PARTIAL" else "NOT_IMPLEMENTED",
                if (avatarAssetsReady) "All six glTF wardrobe variants are packaged; renderer/animation/overlay quality still needs physical-device verification."
                else "One or more bundled glTF avatar assets are missing."
            ),
            ManaDiagnosticModule(
                "game_intelligence",
                "PARTIAL",
                if (gameUsageAccess) "Foreground-package monitoring permission is granted; screen reading and game input/control are not implemented."
                else "Game monitor and launch list are present; owner may enable Usage Access to identify the foreground package."
            ),
            ManaDiagnosticModule(
                "minecraft_companion",
                if (minecraftAssetReady) "PARTIAL" else "NOT_IMPLEMENTED",
                if (minecraftAssetReady) "Bedrock .mcpack is bundled and can be exported; live Android Brain-to-world bridge is not implemented."
                else "Minecraft .mcpack asset is not present in this APK."
            ),
            ManaDiagnosticModule(
                "android_home_role",
                if (homeRoleHeld) "PARTIAL" else "NEEDS_DEVICE_TEST",
                if (homeRoleHeld) "MANA currently holds Android HOME role; physical home/recents behavior is still OEM-dependent."
                else "HOME role is not held by MANA. Use Settings to select MANA through the Android system dialog."
            ),
            ManaDiagnosticModule(
                "android_assistant_role",
                if (assistantRoleHeld) "PARTIAL" else "NEEDS_DEVICE_TEST",
                if (assistantRoleHeld) "MANA currently holds Android Assistant role; power-button gesture depends on OEM firmware."
                else "Assistant role is not held by MANA. Owner can request it through Android RoleManager."
            ),
            ManaDiagnosticModule(
                "call_screening",
                if (callRoleHeld) "PARTIAL" else "NEEDS_DEVICE_TEST",
                if (callRoleHeld) "Android Call Screening role is assigned. Calls are passed through; auto-answer, delay, recording and transcript are not implemented."
                else "Call Screening is not assigned; unknown-caller notifications are inactive until owner selects MANA in Android."
            ),
            ManaDiagnosticModule(
                "vehicle_obd2",
                when {
                    bluetoothAdapter == null -> "BLOCKED"
                    !bluetoothPermissionGranted -> "NEEDS_DEVICE_TEST"
                    else -> "PARTIAL"
                },
                when {
                    bluetoothAdapter == null -> "Bluetooth adapter unavailable; OBD-II Bluetooth Classic SPP cannot be used."
                    !bluetoothPermissionGranted -> "Android 12+ Nearby Devices permission is not granted; OBD-II paired adapter list is not read."
                    else -> "Bluetooth available; paired devices: ${pairedBluetoothCount ?: "unknown"}. Standard read-only ELM327 Mode 01 monitor is present; compatible adapter and live sensor data still need physical test."
                }
            ),
            ManaDiagnosticModule(
                "app_update",
                "PARTIAL",
                "Local APK update gate checks package, version, SHA-256 and signer before standard Android Installer. Stable production signing key and rollback health checks are not configured."
            ),
            ManaDiagnosticModule(
                "diagnostic_export",
                "IMPLEMENTED",
                "Read-only report, JSON export and Android Sharesheet are available; automatic injection into the current ChatGPT conversation is not."
            )
        )
        return ManaDiagnosticReport(
            generatedAtUtc = Instant.now().toString(),
            appVersion = version,
            androidApi = Build.VERSION.SDK_INT,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            permissions = permissions,
            modules = modules,
            limitations = listOf(
                "Автоматическая отправка в текущий диалог ChatGPT не поддерживается Android-приложением.",
                "Этот отчёт не выполняет полный self-test каждого модуля; неподтверждённые функции помечены NEEDS_DEVICE_TEST.",
                "CI и физические тесты устройства в этом локальном отчёте не подтверждаются."
            )
        )
    }

    private fun assetExists(name: String): Boolean = runCatching {
        assets.open(name).use { true }
    }.getOrDefault(false)

    private fun updateModule(id: String, status: String, evidence: String) {
        report = report.copy(modules = report.modules.map { module ->
            if (module.id == id) module.copy(status = status, evidence = evidence) else module
        })
        preview.text = report.toMarkdown()
    }

    private fun runLocalInferenceProbe() {
        val provider = ManaEngineProcessOwner.llamaCppProvider()
        if (provider == null) {
            android.widget.Toast.makeText(this, "MANA Engine не предоставил локальный llama.cpp provider.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        preview.text = report.toMarkdown() + "\n\nПроверяю локальную генерацию…"
        Thread({
            val result = runCatching {
                require(provider.isAvailable()) { "Нет активной GGUF-модели или ресурсов для запуска." }
                val answer = runBlocking {
                    provider.generate("Диагностическая проверка MANA. Ответь только словом OK.")
                }
                require(answer.isNotBlank()) { "Локальный inference вернул пустой ответ." }
                answer
            }
            runOnUiThread {
                result.onSuccess {
                    localInferenceProbePassed = true
                    updateModule(
                        "local_model_runtime",
                        "IMPLEMENTED",
                        "Реальный запрос через MANA Brain local llama.cpp provider вернул непустой ответ в текущей диагностической сессии."
                    )
                    android.widget.Toast.makeText(this, "Локальная модель ответила. Проверка пройдена.", android.widget.Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    updateModule(
                        "local_model_runtime",
                        "NEEDS_DEVICE_TEST",
                        "Реальный локальный inference probe завершился ошибкой: ${error.message ?: error.javaClass.simpleName}"
                    )
                    android.widget.Toast.makeText(this, "Локальный inference не подтверждён: ${error.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }, "MANA-Diagnostic-Local-Inference").apply { isDaemon = true; start() }
    }

    private fun writeExport(name: String, content: String): File {
        val directory = File(cacheDir, "mana-diagnostics").apply { mkdirs() }
        return File(directory, name).apply { writeText(content, Charsets.UTF_8) }
    }

    private fun shareReport() {
        runCatching {
            val file = writeExport("mana-diagnostic-report.md", report.toMarkdown())
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_SUBJECT, "MANA diagnostic report")
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "MANA diagnostic report", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Передать отчёт"))
        }.onFailure { error ->
            preview.append("\n\nНе удалось открыть меню отправки: ${error.javaClass.simpleName}")
        }
    }

    private fun exportJson() {
        runCatching {
            val file = writeExport("mana-diagnostic-report.json", report.toJson())
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Экспортировать отчёт JSON"))
        }.onFailure { error ->
            preview.append("\n\nНе удалось экспортировать отчёт: ${error.javaClass.simpleName}")
        }
    }
}
