package com.mana.launcher

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.mana.os.core.EncryptedFileManaDiaryStore
import com.mana.os.core.ManaDiaryService
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Read-only viewer for Brain-selected avatar expression events. */
class ManaAvatarEmotionJournalActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(4, 12, 27))
        }
        val title = TextView(this).apply {
            text = "Журнал эмоций MANA"
            textSize = 22f
            setTextColor(android.graphics.Color.rgb(226, 240, 255))
        }
        root.addView(title)
        val body = TextView(this).apply {
            textSize = 14f
            setTextColor(android.graphics.Color.rgb(183, 205, 230))
            setPadding(0, dp(14), 0, 0)
        }
        root.addView(body)
        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        val entries = runCatching {
            val store = EncryptedFileManaDiaryStore(
                File(filesDir, "mana/avatar-emotions.bin"),
                ManaAndroidKeyProvider(),
                "mana.avatar.emotions.v1"
            )
            ManaDiaryService(store).search("mana:avatar-emotion")
        }.getOrElse {
            body.text = "Журнал пока недоступен: ${it.message ?: "ошибка хранилища"}"
            return
        }
        if (entries.isEmpty()) {
            body.text = "Записей пока нет. После ответов MANA Brain здесь будут появляться выбранные выражения аватара."
            return
        }
        val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault())
        body.text = entries.sortedByDescending { it.createdAt }.joinToString("\n\n──────────────\n\n") { entry ->
            "${formatter.format(entry.createdAt)}\n${entry.title}\n${entry.body}"
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
