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
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import java.util.UUID

class MainActivity : Activity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  installBuiltInStickerPack()
  val box=LinearLayout(this).apply { orientation=1; setPadding(32,48,32,32); setBackgroundColor(0xFF101114.toInt()) }
  box.addView(TextView(this).apply { text="MANA VOICE"; textSize=28f; setTextColor(0xFFE0E3E8.toInt()) })
  box.addView(TextView(this).apply { text="Клавиатура MANA • голос и стикеры"; textSize=16f; setTextColor(0xFFEAF4FF.toInt()); setPadding(0,12,0,28) })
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
  box.addView(Button(this).apply {
   text="Импортировать стикерпак (ZIP)"
   setOnClickListener {
    val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/zip","application/x-zip-compressed","application/octet-stream")) }
    startActivityForResult(intent,42)
   }
  })
  box.addView(Button(this).apply {
   text="Установить набор в Telegram"
   setOnClickListener { importStickersToTelegram() }
  })
  box.addView(TextView(this).apply {
   text="ZIP хранится в MANA Voice. Для Telegram набор устанавливается отдельно в сам Telegram; в других чатах клавиатура отправляет изображение, если приложение поддерживает вставку изображений."
   textSize=13f; setTextColor(0xFFB7BBC3.toInt()); setPadding(0,16,0,0)
  })
  setContentView(box)
 }

 // The archive is packaged in app/src/main/assets/mana_stickers.zip.
 // Extraction is idempotent: existing built-in and user-imported files are never overwritten.
 private fun installBuiltInStickerPack() {
  val dir=File(filesDir,"stickers").apply { mkdirs() }
  try {
   assets.open("mana_stickers.zip").use { raw ->
    ZipInputStream(raw).use { zip ->
     var count=0
     var total=0L
     while(true) {
      val entry=zip.nextEntry ?: break
      if(!entry.isDirectory && count<32) {
       val leaf=entry.name.substringAfterLast('/').substringAfterLast('\\')
       val ext=leaf.substringAfterLast('.', "").lowercase()
       if(ext in setOf("png","jpg","jpeg","webp")) {
        val safeName=leaf.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target=File(dir,"builtin_$safeName")
        if(!target.exists()) {
         val temp=File(dir,".$safeName.tmp")
         try {
          temp.outputStream().use { out ->
           val buffer=ByteArray(8192)
           var entryBytes=0L
           while(true) {
            val n=zip.read(buffer); if(n<=0) break
            entryBytes+=n; total+=n
            if(entryBytes>2L*1024*1024 || total>20L*1024*1024) throw IOException("Built-in sticker pack exceeds size limit")
            out.write(buffer,0,n)
           }
          }
          if(!temp.renameTo(target)) throw IOException("Cannot install built-in sticker")
          count++
         } finally { if(temp.exists()) temp.delete() }
        }
       }
      }
      zip.closeEntry()
     }
    }
   }
  } catch (_: IOException) {
   // A missing or damaged optional asset must not prevent the keyboard app from opening.
  }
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

 private fun importStickersToTelegram() {
  val dir=File(filesDir,"stickers")
  val files=dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in setOf("png","webp") }?.sortedBy { it.name.lowercase() }.orEmpty()
  if(files.isEmpty()) {
   Toast.makeText(this,"Сначала импортируй PNG или WebP стикеры",Toast.LENGTH_LONG).show()
   return
  }
  val uris=ArrayList<Uri>()
  files.take(120).forEach { file ->
   uris.add(Uri.parse("content://com.mana.voice.stickers/"+Uri.encode(file.name)))
  }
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
  } catch (_: Exception) {
   Toast.makeText(this,"Telegram не найден или не поддерживает импорт наборов на этом устройстве",Toast.LENGTH_LONG).show()
  }
 }

 override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
  super.onRequestPermissionsResult(requestCode,permissions,grantResults)
  if(requestCode==41) Toast.makeText(this,if(grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED) "Голосовой ввод разрешён" else "Разрешение не выдано",Toast.LENGTH_LONG).show()
 }
}