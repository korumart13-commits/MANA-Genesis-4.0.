package com.mana.rebuild

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

/**
 * Clean rebuild entry point.
 *
 * Keep startup deterministic: no model download, Binder connection, background
 * worker, permission prompt, or blocking initialization runs on the UI thread.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = TextView(this).apply {
            text = "MANA GENESIS\n\nЧистая сборка запущена.\nМодули подключаются поэтапно."
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setTextColor(0xFFEAF4FF.toInt())
            setBackgroundColor(0xFF071426.toInt())
        }
        setContentView(content)
    }
}
