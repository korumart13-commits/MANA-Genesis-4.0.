package com.mana.voice

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState)
  val box=LinearLayout(this).apply { orientation=1; setPadding(32,48,32,32); setBackgroundColor(0xFF071426.toInt()) }
  box.addView(TextView(this).apply { text="MANA VOICE"; textSize=28f; setTextColor(0xFF54C8F5.toInt()) })
  box.addView(TextView(this).apply { text="Технологичная клавиатура MANA"; textSize=16f; setTextColor(0xFFEAF4FF.toInt()); setPadding(0,12,0,28) })
  box.addView(Button(this).apply { text="1. Добавить Mana Voice"; setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } })
  box.addView(Button(this).apply { text="2. Выбрать Mana Voice"; setOnClickListener { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() } })
  setContentView(box)
 }
}