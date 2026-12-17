package com.mana.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Setup and smoke-test page for MANA's optional keyboard. */
class ManaKeyboardSettingsActivity : Activity() {
    private val bg = Color.rgb(7, 20, 38)
    private val panel = Color.rgb(16, 43, 80)
    private val ink = Color.rgb(234, 244, 255)
    private val accent = Color.rgb(84, 200, 245)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
            setBackgroundColor(bg)
        }
        root.addView(text("MANA Keyboard", 28, ink, true))
        root.addView(text("Клавиатура и наборы стикеров", 14, accent, true))
        root.addView(text(
            "Работает локально. Кнопка ✦ открывает наборы Unicode-стикеров: «MANA • сияние», «Эмоции», «Реакции» и «Повседневные». Выбранный знак вставляется прямо в активное поле ввода.",
            14, ink, false
        ).apply { setPadding(0, dp(14), 0, dp(20)) })
        root.addView(action("1. Включить клавиатуру MANA") {
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(action("2. Выбрать клавиатуру MANA") {
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.showInputMethodPicker()
        })
        root.addView(action("Открыть тестовое поле") {
            val edit = EditText(this).apply {
                hint = "Проверь клавиатуру и стикеры MANA"
                setTextColor(ink)
                setHintTextColor(Color.LTGRAY)
                textSize = 17f
                minLines = 4
                background = rounded(panel)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            root.addView(edit, 0)
            edit.requestFocus()
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        })
        root.addView(action("Назад") { finish() })
        setContentView(root)
    }

    private fun action(title: String, click: () -> Unit) = text(title, 15, ink, true).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
        background = rounded(panel)
        isClickable = true
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(9) }
    }
    private fun text(value: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
    }
    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(13).toFloat()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
