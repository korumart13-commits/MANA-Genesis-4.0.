package com.kora.debugger

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var report: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = buildReport()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF071426.toInt())
        }
        content.addView(TextView(this).apply {
            text = "KORA Debugger"
            textSize = 26f
            setTextColor(0xFFEAF4FF.toInt())
        })
        content.addView(TextView(this).apply {
            text = report
            textSize = 13f
            setTextColor(0xFF54C8F5.toInt())
            setPadding(0, 20, 0, 20)
        })
        content.addView(Button(this).apply {
            text = "Поделиться диагностическим отчётом"
            setOnClickListener {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "KORA Android diagnostic report")
                    putExtra(Intent.EXTRA_TEXT, report)
                }, "Передать отчёт"))
            }
        })
        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun buildReport(): String {
        val memory = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(memory::getMemoryInfo)
        val stat = StatFs(Environment.getDataDirectory().absolutePath)
        val total = stat.totalBytes
        val free = stat.availableBytes
        return buildString {
            appendLine("KORA Debugger — read-only report")
            appendLine("Generated: ${System.currentTimeMillis()}")
            appendLine("Manufacturer: ${Build.MANUFACTURER}")
            appendLine("Model: ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Build fingerprint: ${Build.FINGERPRINT}")
            appendLine("RAM total: ${formatBytes(info.totalMem)}")
            appendLine("RAM available: ${formatBytes(info.availMem)}")
            appendLine("Data storage total: ${formatBytes(total)}")
            appendLine("Data storage available: ${formatBytes(free)}")
            appendLine("Low memory: ${info.lowMemory}")
            appendLine("Scope: public Android APIs only; no root, no privileged reads, no changes made.")
        }
    }

    private fun formatBytes(value: Long): String = String.format(Locale.ROOT, "%.2f GiB", value / (1024.0 * 1024.0 * 1024.0))
}
