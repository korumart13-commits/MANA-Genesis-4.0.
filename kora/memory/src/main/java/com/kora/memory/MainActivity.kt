package com.kora.memory

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(0xFF071426.toInt())
            addView(TextView(context).apply {
                text = "KORA Memory"
                textSize = 28f
                setTextColor(0xFFEAF4FF.toInt())
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "Локальная долговременная память.\nДанные шифруются ключом Android Keystore.\nGPT-интеграция ожидает поддерживаемого коннектора."
                textSize = 15f
                setTextColor(0xFF54C8F5.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 20, 0, 0)
            })
        })
    }
}
