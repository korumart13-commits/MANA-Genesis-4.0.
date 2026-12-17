package com.mana.voice

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Debug-only host screen used by CI to capture the real MANA Voice IME. */
class KeyboardPreviewActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0xFF080D18.toInt())
        }
        val title = TextView(this).apply {
            text = "MANA Voice • UI Preview"
            textSize = 22f
            setTextColor(0xFFEAF4FF.toInt())
            gravity = Gravity.CENTER
        }
        val edit = EditText(this).apply {
            hint = "Проверь клавиатуру MANA…"
            textSize = 18f
            setSingleLine(false)
            minLines = 2
            setTextColor(0xFFEAF4FF.toInt())
            setHintTextColor(0xFF8297B5.toInt())
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF36B9FF.toInt()))
        }
        root.addView(title, LinearLayout.LayoutParams(-1, 72))
        root.addView(edit, LinearLayout.LayoutParams(-1, 120))
        setContentView(root)
        edit.requestFocus()
        window.decorView.postDelayed({
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }, 700)
    }
}
