package com.mana.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.MessageDigest
import java.time.Instant

/**
 * Read-only security posture review for the MANA app and public Android state.
 * This is not an antivirus, exploit detector, or Pegasus scanner.
 */
class ManaShieldActivity : Activity() {
    private val background = 0xFF071426.toInt()
    private val foreground = 0xFFEAF4FF.toInt()
    private val accent = 0xFF54C8F5.toInt()
    private val muted = 0xFF9CB6D4.toInt()
    private lateinit var reportView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(this@ManaShieldActivity.background)
        }
        root.addView(text("MANA SHIELD", 25, accent, true))
        root.addView(text(
            "Локальный аудит конфигурации приложения и доступных публичных индикаторов Android. Проверка не сканирует другие приложения, не читает закрытые системные журналы и не обещает обнаружение неизвестного spyware.",
            12, muted
        ))
        reportView = text("", 12, foreground)
        root.addView(ScrollView(this).apply { addView(reportView) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button("Обновить проверку") { refreshReport() })
        root.addView(button("Скопировать отчёт") { copyReport() })
        root.addView(button("Настройки безопасности Android") {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
        })
        root.addView(button("Разрешения MANA") {
            startActivity(android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:$packageName")
            ))
        })
        setContentView(root)
        refreshReport()
    }

    private fun refreshReport() {
        reportView.text = buildReport()
    }

    @Suppress("DEPRECATION")
    private fun buildReport(): String {
        val appInfo = packageManager.getApplicationInfo(packageName, 0)
        val packageInfo = packageManager.getPackageInfo(
            packageName,
            if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        )
        val debuggable = appInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        val allowBackup = appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP != 0
        val currentSigners = signerDigests(packageInfo)
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                packageManager.getInstallSourceInfo(packageName).installingPackageName
            } else {
                packageManager.getInstallerPackageName(packageName)
            }
        }.getOrNull() ?: "не указан"
        val keyguard = getSystemService(KeyguardManager::class.java)
        val policy = getSystemService(DevicePolicyManager::class.java)
        val deviceSecure = runCatching { keyguard?.isDeviceSecure == true }.getOrDefault(false)
        val overlayAllowed = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)
        val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val runtimePermissions = listOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.BLUETOOTH_CONNECT
        ).map { permission ->
            val applies = permission != android.Manifest.permission.BLUETOOTH_CONNECT || Build.VERSION.SDK_INT >= 31
            val granted = !applies || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            "${permission.substringAfterLast('.')} = ${if (!applies) "не требуется на этой версии Android" else if (granted) "разрешено" else "не предоставлено"}"
        }
        val updatePermission = Build.VERSION.SDK_INT < 26 ||
            runCatching { packageManager.canRequestPackageInstalls() }.getOrDefault(false)

        return buildString {
            appendLine("MANA SHIELD — ОТЧЁТ READ-ONLY")
            appendLine("Создано UTC: ${Instant.now()}")
            appendLine()
            appendLine("УСТРОЙСТВО")
            appendLine("Модель: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} • API ${Build.VERSION.SDK_INT}")
            appendLine("Security patch: ${Build.VERSION.SECURITY_PATCH.ifBlank { "не предоставлен" }}")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Экран блокировки защищён системным способом: ${status(deviceSecure)}")
            appendLine("Device Owner / Profile Owner: ${status(policy?.isDeviceOwnerApp(packageName) == true || policy?.isProfileOwnerApp(packageName) == true)}")
            appendLine()
            appendLine("КОНФИГУРАЦИЯ MANA")
            appendLine("Пакет: $packageName")
            appendLine("Версия: ${if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode} (${packageInfo.versionName ?: "unknown"})")
            appendLine("Debuggable: ${status(debuggable)}")
            appendLine("Allow backup: ${status(allowBackup)}")
            appendLine("Источник установки: $installer")
            appendLine("Разрешена установка внешних APK: ${status(updatePermission)}")
            appendLine("Подпись(и) APK SHA-256:")
            if (currentSigners.isEmpty()) appendLine("  не удалось прочитать сертификат")
            currentSigners.forEach { appendLine("  $it") }
            appendLine()
            appendLine("РАЗРЕШЕНИЯ")
            appendLine("Overlay: ${status(overlayAllowed)}")
            appendLine("Уведомления: ${status(notificationsAllowed)}")
            runtimePermissions.forEach { appendLine(it) }
            appendLine()
            appendLine("ИНТЕРПРЕТАЦИЯ")
            appendLine(if (debuggable) "Предупреждение: это отладочная сборка; не использовать её как production-релиз." else "Приложение не помечено Android как debuggable.")
            appendLine(if (allowBackup) "Предупреждение: Android backup включён на уровне манифеста." else "Android app backup отключён в манифесте MANA.")
            appendLine("Публичная проверка не имеет доступа к полной цепочке Verified Boot, ядру, памяти других процессов, закрытым логам или сканированию всех установленных приложений.")
            appendLine("MANA Shield не является антивирусом и не может гарантировать обнаружение Pegasus или неизвестного целевого spyware.")
            appendLine("Ничего не изменено; отчёт сформирован только из доступных read-only API.")
        }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val signingInfo = info.signingInfo ?: return emptyList()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else info.signatures.orEmpty()
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.distinct().sorted()
    }

    private fun status(value: Boolean): String = if (value) "ДА" else "НЕТ / НЕ ПОДТВЕРЖДЕНО"

    private fun copyReport() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("MANA Shield report", reportView.text))
        android.widget.Toast.makeText(this, "Отчёт MANA Shield скопирован.", android.widget.Toast.LENGTH_SHORT).show()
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
