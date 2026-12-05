package com.mana.voice

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.MediaStore
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import java.util.UUID

class MainActivity : Activity() {
 private lateinit var statusView: TextView
 private lateinit var enableButton: Button
 private lateinit var selectButton: Button

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val box=LinearLayout(this).apply { orientation=1; setPadding(32,48,32,32); setBackgroundColor(0xFF101114.toInt()) }
  box.addView(TextView(this).apply { text="MANA VOICE"; textSize=28f; setTextColor(0xFFE0E3E8.toInt()) })
  box.addView(TextView(this).apply { text="Клавиатура MANA • голос и стикеры"; textSize=16f; setTextColor(0xFFEAF4FF.toInt()); setPadding(0,12,0,16) })
  statusView = TextView(this).apply {
   textSize=14f; setTextColor(0xFFB7DFFF.toInt()); setPadding(0,0,0,20)
   contentDescription="Состояние включения клавиатуры MANA Voice"
  }
  box.addView(statusView)
  val themeTitle = TextView(this).apply {
   text = "ВНЕШНИЙ ВИД КЛАВИАТУРЫ"
   textSize = 14f; setTextColor(0xFF54C8F5.toInt()); setPadding(0, 8, 0, 8)
  }
  box.addView(themeTitle)
  val themeStatus = TextView(this).apply {
   textSize = 13f; setTextColor(0xFFEAF4FF.toInt()); setPadding(0, 0, 0, 8)
  }
  fun refreshThemeStatus() {
   val selected = getSharedPreferences("mana_voice", MODE_PRIVATE).getInt("keyboard_theme", 1)
   themeStatus.text = "Выбрана тема: " + if (selected == 1) "MANA Voice" else "MANA Infinity"
  }
  box.addView(themeStatus)
  box.addView(Button(this).apply {
   text = "Тема 1 — MANA Voice"
   setOnClickListener {
    getSharedPreferences("mana_voice", MODE_PRIVATE).edit().putInt("keyboard_theme", 1).apply()
    refreshThemeStatus()
    Toast.makeText(this@MainActivity, "Тема MANA Voice выбрана", Toast.LENGTH_SHORT).show()
   }
  })
  box.addView(Button(this).apply {
   text = "Тема 2 — MANA Infinity"
   setOnClickListener {
    getSharedPreferences("mana_voice", MODE_PRIVATE).edit().putInt("keyboard_theme", 2).apply()
    refreshThemeStatus()
    Toast.makeText(this@MainActivity, "Тема MANA Infinity выбрана", Toast.LENGTH_SHORT).show()
   }
  })
  refreshThemeStatus()
  enableButton = Button(this).apply {
   text="1. Включить MANA Voice"
   setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
  }
  box.addView(enableButton)
  selectButton = Button(this).apply {
   text="2. Выбрать MANA Voice"
   setOnClickListener { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
  }
  box.addView(selectButton)
  box.addView(Button(this).apply {
   text=if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) "Микрофон разрешён" else "Разрешить микрофон"
   setOnClickListener {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
     requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
    else Toast.makeText(this@MainActivity,"Микрофон уже разрешён",Toast.LENGTH_SHORT).show()
   }
  })
  box.addView(Button(this).apply {
   text="Импортировать стикерпак (ZIP)"
   setOnClickListener {
    val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")) }
    startActivityForResult(intent,42)
   }
  })
  box.addView(Button(this).apply {
   text="Подготовить стикерпак для MAX"
   setOnClickListener { exportStickerFilesFor("MAX","https://max.ru/stickers") }
  })
  box.addView(Button(this).apply {
   text="Подготовить стикеры для VK"
   setOnClickListener { exportStickerFilesFor("VK","https://vk.com") }
  })
  box.addView(Button(this).apply {
   text="Установить набор в Telegram"
   setOnClickListener { importStickersToTelegram() }
  })
  box.addView(TextView(this).apply {
   text="MAX: MANA сохранит изображения в Pictures/MANA Voice и откроет официальный бот @stickers. Нажми «Начать» → «Создать набор» → добавь файлы и сохрани набор (нужен Цифровой ID). VK: открой групповую беседу → панель стикеров → значок облака → создай UGC-набор из сохранённых файлов; он будет доступен в этой беседе. Прямая вставка изображения с клавиатуры не равна отправке нативного стикера."
   textSize=13f; setTextColor(0xFFB7BBC3.toInt()); setPadding(0,16,0,0)
  })
  setContentView(box)
 }

 override fun onResume() {
  super.onResume()
  refreshKeyboardStatus()
 }

 private fun refreshKeyboardStatus() {
  val imeManager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
  val serviceName = ManaImeService::class.java.name
  val enabled = imeManager.enabledInputMethodList.any {
   it.packageName == packageName && it.serviceName == serviceName
  }
  val selectedId = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
  val selected = selectedId == "$packageName/$serviceName"
  statusView.text = when {
   selected -> "Статус: MANA Voice включена и выбрана. Открой любое поле ввода, чтобы пользоваться клавиатурой."
   enabled -> "Статус: MANA Voice включена. Нажми «Выбрать», чтобы сделать её активной."
   else -> "Статус: MANA Voice пока не включена. Открой настройки клавиатур Android и разреши MANA Voice."
  }
  enableButton.text = if (enabled) "1. MANA Voice включена — настройки" else "1. Включить MANA Voice"
  selectButton.text = if (selected) "2. MANA Voice выбрана" else "2. Выбрать MANA Voice"
  selectButton.isEnabled = enabled
 }

 override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
  super.onActivityResult(requestCode,resultCode,data)
  if(requestCode==42 && resultCode==RESULT_OK) data?.data?.let { importStickerZip(it) }
 }

 private fun importStickerZip(uri: Uri) {
  val created=mutableListOf<File>()
  try {
   val dir=File(filesDir,"stickers").apply { mkdirs() }
   var count=0
   var total=0L
   contentResolver.openInputStream(uri)?.use { raw ->
    ZipInputStream(raw).use { zip ->
     while(true) {
      val entry=zip.nextEntry ?: break
      if(!entry.isDirectory) {
       val name=entry.name.substringAfterLast('/').substringAfterLast('\\')
       val ext=name.substringAfterLast('.', "").lowercase()
       if(ext in setOf("png","jpg","jpeg","webp") && count<100) {
        val out=File(dir,"import_${UUID.randomUUID()}_${count}.${ext}")
        val temp=File(dir,".${out.name}.tmp")
        try {
         temp.outputStream().use { dest ->
          val buffer=ByteArray(8192)
          var size=0L
          while(true) {
           val n=zip.read(buffer); if(n<=0) break
           size+=n; total+=n
           if(size>8L*1024*1024 || total>30L*1024*1024) throw IllegalArgumentException("Стикерпак превышает лимит 30 МБ")
           dest.write(buffer,0,n)
          }
         }
         if(!temp.renameTo(out)) throw IOException("Не удалось сохранить стикер")
         created.add(out)
         count++
        } finally { if(temp.exists()) temp.delete() }
       }
      }
      zip.closeEntry()
     }
    }
   } ?: throw IllegalStateException("Не удалось открыть ZIP")
   Toast.makeText(this,"Импортировано изображений: $count",Toast.LENGTH_LONG).show()
  } catch(e: Exception) {
   created.forEach { it.delete() }
   Toast.makeText(this,"Ошибка импорта: ${e.message ?: "неверный ZIP"}",Toast.LENGTH_LONG).show()
  }
 }


 private fun exportStickerFilesFor(platform:String, openUrl:String) {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
   Toast.makeText(this,"Автоматический экспорт в галерею поддерживается на Android 10 и новее",Toast.LENGTH_LONG).show()
   return
  }
  val dir=File(filesDir,"stickers")
  val limit=if(platform=="VK") 96 else 100
  val files=dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in setOf("png","jpg","jpeg","webp") }
   ?.sortedBy { it.name.lowercase() }?.take(limit).orEmpty()
  if(files.isEmpty()) {
   Toast.makeText(this,"Сначала импортируй ZIP со стикерами",Toast.LENGTH_LONG).show()
   return
  }

  var exported=0
  var skipped=0
  files.forEachIndexed { index, file ->
   val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
   BitmapFactory.decodeFile(file.absolutePath,bounds)
   if(bounds.outWidth<288 || bounds.outHeight<288 || bounds.outWidth<=0 || bounds.outHeight<=0) {
    skipped++
    return@forEachIndexed
   }

   val sourceIsWebp=file.extension.equals("webp",ignoreCase=true)
   val outExt=if(sourceIsWebp) "png" else file.extension.lowercase()
   val mime=if(outExt=="jpg" || outExt=="jpeg") "image/jpeg" else "image/png"
   val values=ContentValues().apply {
    put(MediaStore.Images.Media.DISPLAY_NAME,"MANA_Sticker_${index+1}.$outExt")
    put(MediaStore.Images.Media.MIME_TYPE,mime)
    put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/MANA Voice")
    put(MediaStore.Images.Media.IS_PENDING,1)
   }
   val uri=contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
   if(uri==null) {
    skipped++
    return@forEachIndexed
   }
   try {
    contentResolver.openOutputStream(uri,"w")?.use { output ->
     if(sourceIsWebp) {
      val bitmap=BitmapFactory.decodeFile(file.absolutePath)
       ?: throw IOException("Не удалось прочитать ${file.name}")
      try {
       if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,output))
        throw IOException("Не удалось преобразовать ${file.name}")
      } finally { bitmap.recycle() }
     } else {
      file.inputStream().use { input -> input.copyTo(output) }
     }
    } ?: throw IOException("Не удалось сохранить ${file.name}")
    val ready=ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) }
    contentResolver.update(uri,ready,null,null)
    exported++
   } catch (_: Exception) {
    contentResolver.delete(uri,null,null)
    skipped++
   }
  }

  if(exported==0) {
   Toast.makeText(this,"Не найдено изображений подходящего размера (минимум 288×288)",Toast.LENGTH_LONG).show()
   return
  }
  val nextStep=if(platform=="MAX") "Откроется официальный бот @stickers. Для создания набора нужен Цифровой ID."
   else "Открой групповую беседу VK → стикеры → значок облака → создать набор."
  Toast.makeText(this,"Подготовлено для $platform: $exported. Пропущено: $skipped. $nextStep",Toast.LENGTH_LONG).show()
  try {
   startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(openUrl)))
  } catch (_: Exception) {
   Toast.makeText(this,"Файлы сохранены в Pictures/MANA Voice. Открой $platform и добавь их в собственный стикерпак.",Toast.LENGTH_LONG).show()
  }
 }

 private fun isTelegramSticker(file:File):Boolean {
  if(file.extension.lowercase() !in setOf("png","webp") || file.length()>512L*1024L) return false
  val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
  BitmapFactory.decodeFile(file.absolutePath,bounds)
  if(bounds.outWidth<=0 || bounds.outHeight<=0 ||
     bounds.outWidth>512 || bounds.outHeight>512 ||
     maxOf(bounds.outWidth,bounds.outHeight)!=512) return false
  val bitmap=BitmapFactory.decodeFile(file.absolutePath) ?: return false
  try {
   if(!bitmap.hasAlpha()) return false
   // Telegram's static sticker importer expects an actual transparent layer, not an opaque photo.
   var transparent=false
   loop@ for(y in 0 until bitmap.height step 2) {
    for(x in 0 until bitmap.width step 2) {
     if((bitmap.getPixel(x,y) ushr 24) < 250) { transparent=true; break@loop }
    }
   }
   return transparent
  } finally { bitmap.recycle() }
 }

 private fun importStickersToTelegram() {
  val dir=File(filesDir,"stickers")
  val allFiles=dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() }.orEmpty()
  val files=allFiles.filter { isTelegramSticker(it) }.take(120)
  if(files.isEmpty()) {
   Toast.makeText(this,"Для Telegram нужны прозрачные PNG/WebP до 512 КБ, размером до 512×512 и с одной стороной 512 px. В текущем наборе таких файлов не найдено.",Toast.LENGTH_LONG).show()
   return
  }
  val uris=ArrayList<Uri>()
  files.forEach { file ->
   uris.add(Uri.parse("content://com.mana.voice.stickers/"+Uri.encode(file.name)))
  }
  // Telegram requires one emoji association per imported static sticker.
  val emojis=ArrayList<String>().apply { repeat(uris.size) { add("🙂") } }
  val intent=Intent("org.telegram.messenger.CREATE_STICKER_PACK").apply {
   putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
   putStringArrayListExtra("STICKER_EMOJIS",emojis)
   putExtra("IMPORTER",packageName)
   type="image/*"
   addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
  try {
   startActivity(intent)
   val skipped=allFiles.size-files.size
   Toast.makeText(this,"Передано в Telegram: ${files.size} стикеров. Несовместимых файлов: ${skipped}.",Toast.LENGTH_LONG).show()
  } catch (_: Exception) {
   Toast.makeText(this,"Telegram не найден или не поддерживает импорт наборов на этом устройстве",Toast.LENGTH_LONG).show()
  }
 }

 override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
  super.onRequestPermissionsResult(requestCode,permissions,grantResults)
  if(requestCode==41) Toast.makeText(this,if(grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED) "Голосовой ввод разрешён" else "Разрешение не выдано",Toast.LENGTH_LONG).show()
 }
}