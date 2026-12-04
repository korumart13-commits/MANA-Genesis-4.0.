package com.mana.voice

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val box=LinearLayout(this).apply { orientation=1; setPadding(32,48,32,32); setBackgroundColor(0xFF101114.toInt()) }
  box.addView(TextView(this).apply { text="MANA VOICE"; textSize=28f; setTextColor(0xFFE0E3E8.toInt()) })
  box.addView(TextView(this).apply { text="Клавиатура MANA • голосовой ввод"; textSize=16f; setTextColor(0xFFEAF4FF.toInt()); setPadding(0,12,0,28) })
  box.addView(Button(this).apply { text="1. Добавить Mana Voice"; setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } })
  box.addView(Button(this).apply { text="2. Выбрать Mana Voice"; setOnClickListener { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() } })
  box.addView(Button(this).apply {
   text=if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) "Микрофон разрешён" else "Разрешить микрофон"
   setOnClickListener {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
     requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
    else Toast.makeText(this@MainActivity,"Микрофон уже разрешён",Toast.LENGTH_SHORT).show()
   }
  })
  setContentView(box)
 }
 override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
  super.onRequestPermissionsResult(requestCode,permissions,grantResults)
  if(requestCode==41) Toast.makeText(this,if(grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED) "Голосовой ввод разрешён" else "Разрешение не выдано",Toast.LENGTH_LONG).show()
 }
}