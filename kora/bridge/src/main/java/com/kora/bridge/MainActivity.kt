package com.kora.bridge

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(0xFF071426.toInt())
        }
        root.addView(TextView(this).apply {
            text = "KORA2.4"
            textSize = 30f
            setTextColor(0xFFEAF4FF.toInt())
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Bridge • локальный интерфейс компонентов"
            textSize = 16f
            setTextColor(0xFF54C8F5.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 24)
        })
        root.addView(TextView(this).apply {
            text = "Состояние: локальный мост установлен\n\nОфициальный ChatGPT не подключён автоматически.\nДоступ к API открыт только приложениям КОРА,\nподписанным доверенным сертификатом."
            textSize = 14f
            setTextColor(0xFFEAF4FF.toInt())
            gravity = Gravity.CENTER
        })
        setContentView(root)
    }
}
