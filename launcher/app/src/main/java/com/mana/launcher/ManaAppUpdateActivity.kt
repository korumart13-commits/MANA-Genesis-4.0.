package com.mana.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

internal object ManaAppUpdatePolicy {
    fun validationError(
        installedPackage: String,
        installedVersion: Long,
        installedSignerDigests: List<String>,
        candidatePackage: String,
        candidateVersion: Long,
        candidateSignerDigests: List<String>
    ): String? {
        if (candidatePackage != installedPackage) return "Package ID не совпадает с установленной MANA."
        if (candidateVersion <= installedVersion) return "Версия APK не новее установленной версии."
        if (installedSignerDigests.isEmpty() || candidateSignerDigests.isEmpty()) {
            return "Не удалось получить сертификат подписи APK."
        }
        if (installedSignerDigests.map(String::lowercase).sorted() !=
            candidateSignerDigests.map(String::lowercase).sorted()
        ) return "Сертификат APK не совпадает с установленной MANA; обновление заблокировано."
        return null
    }
}

/**
 * Owner-confirmed local APK update gate.
 *
 * The activity never installs silently. It validates package identity, version and
 * the installed signing certificate before handing the staged APK to Android's
 * Package Installer. Android remains responsible for the final update confirmation.
 */
class ManaAppUpdateActivity : Activity() {
    private val foreground = 0xFFEAF4FF.toInt()
    private val muted = 0xFF9CB6D4.toInt()
    private val accent = 0xFF54C8F5.toInt()
    private lateinit var status: TextView
    private var verifiedApk: File? = null
    private var verifiedSha256: String? = null
    private var verifiedVersion: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(text("MANA APP UPDATE", 24, accent, true))
        root.addView(text(
            "Выбери APK обновления. MANA проверит package ID, номер версии и SHA-256 сертификата подписи относительно уже установленного приложения. Несовпадение блокирует установку. Успешная проверка не заменяет штатное подтверждение Android.",
            12, muted
        ))
        status = text("Ожидаю APK для проверки.", 13, foreground)
        root.addView(ScrollView(this).apply { addView(status) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(button("Выбрать APK обновления") { chooseApk() })
        root.addView(button("Проверить и продолжить установку") { confirmAndInstall() })
        root.addView(button("Разрешения установки Android") { openInstallPermissionSettings() })
        setContentView(root)
        cleanupOldStagingFiles()
    }

    private fun chooseApk() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/vnd.android.package-archive",
                "application/octet-stream"
            ))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_APK)
    }

    @Deprecated("SAF APK selection result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_APK) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) stageAndVerify(uri)
        } else if (requestCode == REQUEST_UNKNOWN_SOURCES) {
            if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) {
                confirmAndInstall()
            } else {
                status.text = "Android не разрешил установку APK для MANA. Ничего не установлено."
            }
        }
    }

    private fun stageAndVerify(uri: Uri) {
        verifiedApk = null
        verifiedSha256 = null
        verifiedVersion = null
        status.text = "Копирую выбранный APK во временное приватное хранилище и считаю SHA-256…"
        Thread({
            val result = runCatching {
                val staging = File(cacheDir, "mana-updates").apply {
                    check(exists() || mkdirs()) { "Не удалось создать приватную папку для обновления." }
                }
                val stat = StatFs(staging.absolutePath)
                require(stat.availableBytes > MIN_FREE_BYTES) {
                    "Недостаточно свободного места для безопасной проверки APK."
                }
                val file = File(staging, "mana-update-candidate.apk")
                val digest = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            require(bytes in 1..MAX_APK_BYTES) { "APK пустой или превышает лимит 1 ГБ." }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                        output.fd.sync()
                    }
                } ?: error("Android не смог открыть выбранный APK.")
                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                val candidate = packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_SIGNING_CERTIFICATES
                ) ?: error("Android не смог прочитать манифест APK.")
                val installed = packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val candidateSigners = signerDigests(candidate)
                val installedSigners = signerDigests(installed)
                val installedVersion = installed.longVersionCode
                val error = ManaAppUpdatePolicy.validationError(
                    installedPackage = packageName,
                    installedVersion = installedVersion,
                    installedSignerDigests = installedSigners,
                    candidatePackage = candidate.packageName.orEmpty(),
                    candidateVersion = candidate.longVersionCode,
                    candidateSignerDigests = candidateSigners
                )
                require(error == null) { error ?: "APK update validation failed." }
                VerifiedCandidate(
                    file = file,
                    sha256 = sha256,
                    version = candidate.longVersionCode,
                    versionName = candidate.versionName ?: "unknown",
                    bytes = bytes,
                    signingDigest = candidateSigners.joinToString(", ")
                )
            }
            runOnUiThread {
                result.onSuccess { candidate ->
                    verifiedApk = candidate.file
                    verifiedSha256 = candidate.sha256
                    verifiedVersion = candidate.version
                    status.text = buildString {
                        appendLine("APK ПРОВЕРЕН")
                        appendLine("Package: $packageName")
                        appendLine("Новая версия: ${candidate.version} (${candidate.versionName})")
                        appendLine("Размер: ${candidate.bytes} байт")
                        appendLine("SHA-256 файла: ${candidate.sha256}")
                        appendLine("SHA-256 сертификата: ${candidate.signingDigest}")
                        appendLine("Подпись совпадает с установленной MANA; версия выше.")
                        appendLine("App data не очищаются; финальное решение принимает Android Package Installer.")
                    }
                }.onFailure { error ->
                    verifiedApk = null
                    status.text = "ОБНОВЛЕНИЕ ЗАБЛОКИРОВАНО\n${error.message ?: error.javaClass.simpleName}\n\nФайл не передан установщику Android."
                }
            }
        }, "MANA-APK-Verify").apply { isDaemon = true; start() }
    }

    private data class VerifiedCandidate(
        val file: File,
        val sha256: String,
        val version: Long,
        val versionName: String,
        val bytes: Long,
        val signingDigest: String
    )

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val signingInfo = info.signingInfo ?: return emptyList()
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.apkContentsSigners
        } else {
            info.signatures.orEmpty()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.distinct().sorted()
    }

    private fun confirmAndInstall() {
        val file = verifiedApk
        val digest = verifiedSha256
        val version = verifiedVersion
        if (file == null || digest == null || version == null || !file.isFile) {
            status.text = "Сначала выбери APK и дождись успешной проверки подписи, package ID и версии."
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Открыть штатный установщик Android?")
            .setMessage(
                "MANA проверила package ID, новую versionCode, совпадение сертификата и SHA-256 файла $digest. " +
                    "Android откроет стандартное подтверждение обновления; приложение не устанавливается скрытно."
            )
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Открыть Android Installer") { _, _ -> launchAndroidInstaller(file) }
            .show()
    }

    private fun launchAndroidInstaller(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            openInstallPermissionSettings()
            return
        }
        runCatching {
            verifyCandidateAgain(file)
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }.onFailure { error ->
            status.append("\n\nПовторная проверка не пройдена; Android Installer не открыт: ${error.message}")
        }
    }

    private fun verifyCandidateAgain(file: File) {
        val expectedHash = verifiedSha256 ?: error("No verified candidate hash.")
        val expectedVersion = verifiedVersion ?: error("No verified candidate version.")
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
        require(actualHash == expectedHash) { "Staged APK SHA-256 changed after validation." }
        val candidate = packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: error("Staged APK metadata is unreadable.")
        val installed = packageManager.getPackageInfo(
            packageName,
            PackageManager.GET_SIGNING_CERTIFICATES
        )
        val problem = ManaAppUpdatePolicy.validationError(
            installedPackage = packageName,
            installedVersion = installed.longVersionCode,
            installedSignerDigests = signerDigests(installed),
            candidatePackage = candidate.packageName.orEmpty(),
            candidateVersion = candidate.longVersionCode,
            candidateSignerDigests = signerDigests(candidate)
        )
        require(problem == null) { problem ?: "APK update validation failed." }
        require(candidate.longVersionCode == expectedVersion) {
            "Candidate version changed after initial validation."
        }
    }

    private fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < 26) {
            status.text = "На этой версии Android специальный доступ не требуется."
            return
        }
        runCatching {
            startActivityForResult(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                REQUEST_UNKNOWN_SOURCES
            )
        }.onFailure { error -> status.text = "Не удалось открыть настройки установки APK: ${error.message}" }
    }

    private fun cleanupOldStagingFiles() {
        runCatching {
            File(cacheDir, "mana-updates").listFiles()?.forEach { file ->
                if (System.currentTimeMillis() - file.lastModified() > STAGING_RETENTION_MS) file.delete()
            }
        }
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

    companion object {
        private const val REQUEST_APK = 8201
        private const val REQUEST_UNKNOWN_SOURCES = 8202
        private const val MAX_APK_BYTES = 1L * 1024L * 1024L * 1024L
        private const val MIN_FREE_BYTES = 128L * 1024L * 1024L
        private const val STAGING_RETENTION_MS = 3L * 24L * 60L * 60L * 1000L
    }
}
