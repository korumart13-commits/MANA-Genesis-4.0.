package com.mana.rebuild.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.os.StatFs
import java.util.Locale

/**
 * Read-only diagnostics available to an ordinary Android application.
 * It deliberately avoids private system APIs, identifiers, root, and log scraping.
 */
object ManaDiagnostics {
    fun createReport(context: Context): String {
        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)

        val dataStats = StatFs(context.filesDir.absolutePath)
        val storageTotal = dataStats.totalBytes
        val storageAvailable = dataStats.availableBytes

        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        val batteryLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val batteryScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (batteryLevel >= 0 && batteryScale > 0) {
            (batteryLevel * 100) / batteryScale
        } else null
        val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL

        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val appVersion = "${packageInfo.versionName ?: "unknown"} (${packageInfo.versionCode})"

        return buildString {
            appendLine("MANA — отчёт диагностики (только чтение)")
            appendLine("Время отчёта: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())}")
            appendLine()
            appendLine("УСТРОЙСТВО")
            appendLine("Производитель: ${Build.MANUFACTURER}")
            appendLine("Модель: ${Build.MODEL}")
            appendLine("Устройство: ${Build.DEVICE}")
            appendLine("Плата: ${Build.BOARD}")
            appendLine("Архитектуры ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine()
            appendLine("ANDROID")
            appendLine("Версия: ${Build.VERSION.RELEASE}")
            appendLine("SDK: ${Build.VERSION.SDK_INT}")
            appendLine("Сборка: ${Build.DISPLAY}")
            appendLine("Fingerprint: ${Build.FINGERPRINT}")
            appendLine()
            appendLine("РЕСУРСЫ")
            appendLine("ОЗУ всего: ${memory.totalMem / (1024 * 1024)} MiB")
            appendLine("ОЗУ доступно: ${memory.availMem / (1024 * 1024)} MiB")
            appendLine("Низкий запас ОЗУ: ${memory.lowMemory}")
            appendLine("Внутреннее хранилище всего: ${storageTotal / (1024 * 1024)} MiB")
            appendLine("Внутреннее хранилище свободно: ${storageAvailable / (1024 * 1024)} MiB")
            appendLine()
            appendLine("БАТАРЕЯ")
            appendLine("Уровень: ${batteryPercent?.let { "$it%" } ?: "недоступен"}")
            appendLine("Зарядка: ${if (charging) "да" else "нет/неизвестно"}")
            appendLine()
            appendLine("MANA")
            appendLine("Версия приложения: $appVersion")
            appendLine("Время работы Android с загрузки: ${SystemClock.elapsedRealtime() / 1000} сек.")
            appendLine()
            appendLine("ГРАНИЦЫ ДОСТУПА")
            appendLine("Это безопасный отчёт обычного приложения. Он не читает данные других приложений,")
            appendLine("закрытые системные журналы, IMEI, SMS, контакты и не меняет настройки телефона.")
            appendLine("Для полного Android bugreport требуется отдельное подтверждение через ADB/системные средства.")
        }
    }

    fun createExportIntent(): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "text/plain"
        putExtra(Intent.EXTRA_TITLE, "MANA-diagnostics.txt")
    }
}
