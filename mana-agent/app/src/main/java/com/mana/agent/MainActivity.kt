package com.mana.agent

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var endpoint: EditText
    private lateinit var token: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
            setBackgroundColor(Color.rgb(7, 20, 38))
        }
        fun text(value: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply { this.text = value; textSize = size; setTextColor(color); setPadding(0, 10, 0, 10) }
        root.addView(text("MANA AGENT", 28f))
        root.addView(text("Исполнительное приложение единой MANA", 14f, 0xFF9CCEF5.toInt()))
        status = text("BRAIN: НЕ ПОДКЛЮЧЕНА", 16f, 0xFFFFC76A.toInt())
        root.addView(status)
        root.addView(text("Адрес MANA Engine Bridge", 14f))
        endpoint = EditText(this).apply { hint = "https://адрес-моста"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(0xFF9AAFC4.toInt()) }
        root.addView(endpoint)
        root.addView(text("Токен доступа (не передавайте его никому)", 14f))
        token = EditText(this).apply { hint = "Bearer token"; setSingleLine(); inputType = 0x81; setTextColor(Color.WHITE) }
        root.addView(token)
        val connect = Button(this).apply { text = "Проверить подключение"; setOnClickListener { status.text = "АДРЕС И ТОКЕН ВВЕДЕНЫ — ПРОВЕРКА МОСТА ЕЩЁ НЕ РЕАЛИЗОВАНА"; status.setTextColor(0xFFFFC76A.toInt()) } }
        root.addView(connect)
        root.addView(text("Модули", 20f))
        root.addView(text("• Brain Bridge — настройка адреса и авторизации\n• Observer — требует отдельного согласия Android (пока не реализован)\n• Agent Control — действия пока отключены\n• Game Intelligence — только разрешённые сценарии; пока не реализован\n• Memory — единая память принадлежит MANA Brain", 15f, 0xFFD6E8F8.toInt()))
        root.addView(text("Безопасность: нет скрытого наблюдения, обхода защит или автоматических необратимых действий. Android может ограничивать фоновые задачи.", 13f, 0xFF9CCEF5.toInt()))
        setContentView(ScrollView(this).apply { addView(root) })
    }
}
