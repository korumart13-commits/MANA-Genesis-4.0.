package com.mana.launcher

import android.app.Activity
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Read-only game session and resource monitor.
 *
 * It does not capture another app's screen, inject input, read game memory or control
 * gameplay. Usage Access is owner-granted in Android Settings. Games launch only when
 * the owner taps a listed game.
 */
class ManaGameIntelligenceActivity : Activity() {
    private val foreground = 0xFFEAF4FF.toInt()
    private val muted = 0xFF9CB6D4.toInt()
    private val accent = 0xFF54C8F5.toInt()
    private val panel = 0xFF102B50.toInt()
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var resourceReport: TextView
    private lateinit var games: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(24))
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(text("MANA • GAME INTELLIGENCE", 23, accent, true))
        root.addView(text(
            "Локальный монитор игровых приложений и ресурсов телефона. Без снимков чужого экрана, Accessibility-ввода, чтения памяти игры или управления игровым процессом.",
            12, muted
        ))
        status = text("Активное приложение пока не проверено.", 14, foreground, true)
        root.addView(status)
        root.addView(button("Обновить статус") { refresh() })
        root.addView(button("Разрешение Usage Access") {
            runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                .onFailure { showMessage("Android не открыл Usage Access: ${it.message}") }
        })
        resourceReport = text("", 12, foreground)
        root.addView(resourceReport)
        root.addView(text("УСТАНОВЛЕННЫЕ ИГРЫ", 14, accent, true))
        games = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(games)
        root.addView(text(
            "Ограничения: MANA может определять foreground package и состояние собственных ресурсов. Она не читает игровой экран и не выдаёт команды от имени игрока. Для конкретных игр нужны официальные API/SDK или отдельный поддерживаемый мод/behavior pack.",
            11, muted
        ))
        setContentView(ScrollView(this).apply { addView(root) })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::root.isInitialized) refresh()
    }

    private fun refresh() {
        val monitor = ManaGameSessionMonitor(this)
        if (!monitor.hasUsageAccess()) {
            status.text = "Usage Access: НЕ ПРЕДОСТАВЛЕН. Активную игру определить нельзя."
        } else {
            val active = runCatching { monitor.foregroundPackage() }.getOrNull()
            val label = active?.let(::applicationLabel)
            status.text = if (active == null) {
                "Usage Access предоставлен. Активный пакет за последние 30 минут не определён."
            } else {
                "Активное приложение: ${label ?: active}\nПакет: $active"
            }
        }
        resourceReport.text = buildResourceReport()
        games.removeAllViews()
        val installed = findGames()
        games.addView(text("Найдено: ${installed.size}", 12, muted, true))
        if (installed.isEmpty()) {
            games.addView(text(
                "Установленные игры не найдены по именам/пакетам. Добавь игру обычным способом или воспользуйся поиском приложений в MANA.",
                11, muted
            ))
        } else {
            installed.forEach { info ->
                val packageName = info.activityInfo.packageName
                val label = info.loadLabel(packageManager)?.toString() ?: packageName
                games.addView(button("ОТКРЫТЬ  $label") {
                    val launch = packageManager.getLaunchIntentForPackage(packageName)
                    if (launch == null) showMessage("Для $label нет доступного launcher intent.")
                    else runCatching { startActivity(launch) }
                        .onFailure { showMessage("Не удалось открыть $label: ${it.message}") }
                })
            }
        }
    }

    private fun findGames(): List<ResolveInfo> {
        val terms = listOf(
            "minecraft", "roblox", "genshin", "stardew", "terraria", "steam",
            "pubg", "fortnite", "free fire", "clash", "game", "игр"
        )
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            packageManager.queryIntentActivities(intent, 0)
                .distinctBy { it.activityInfo.packageName }
                .filter { info ->
                    val label = info.loadLabel(packageManager)?.toString().orEmpty().lowercase(Locale.ROOT)
                    val packageName = info.activityInfo.packageName.lowercase(Locale.ROOT)
                    terms.any { term -> term in label || term.replace(" ", "") in packageName }
                }
                .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale.ROOT) }
        }.getOrDefault(emptyList())
    }

    private fun applicationLabel(packageName: String): String? = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()

    private fun buildResourceReport(): String {
        val snapshot = ManaResourceGovernor.snapshot(this)
        val power = getSystemService(PowerManager::class.java)
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            when (power.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Нормальная"
                PowerManager.THERMAL_STATUS_LIGHT -> "Лёгкая"
                PowerManager.THERMAL_STATUS_MODERATE -> "Умеренная"
                PowerManager.THERMAL_STATUS_SEVERE -> "Высокая"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Критическая"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Аварийная"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Выключение"
                else -> "Неизвестна"
            }
        } else "Не поддерживается API"
        return buildString {
            appendLine("РЕСУРСЫ УСТРОЙСТВА (read-only)")
            appendLine("RAM: ${snapshot.availableRamMb} / ${snapshot.totalRamMb} МБ доступно")
            appendLine("PSS MANA: ${snapshot.appPssMb} МБ")
            appendLine("Режим: ${snapshot.recommendedProfile}")
            appendLine("Мало памяти: ${if (snapshot.lowMemory) "ДА" else "НЕТ"}")
            appendLine("Тепловой статус: $thermal")
            appendLine("Энергосбережение: ${if (power.isPowerSaveMode) "включено" else "выключено"}")
            appendLine("Батарея: ${if (batteryPercent >= 0) "$batteryPercent%" else "не определена"}")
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

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        setOnClickListener { action() }
    }

    private fun showMessage(value: String) {
        android.widget.Toast.makeText(this, value, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
