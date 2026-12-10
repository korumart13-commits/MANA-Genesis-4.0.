package com.mana.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Drafts messages in the owner's installed apps. MANA never sends messages itself. */
class ManaCommunicationManagerActivity : Activity() {
    private val pageColor = Color.rgb(7, 20, 38)
    private val panelColor = Color.rgb(16, 43, 80)
    private val textColor = Color.rgb(234, 244, 255)
    private val mutedColor = Color.rgb(156, 182, 212)
    private lateinit var recipient: EditText
    private lateinit var subject: EditText
    private lateinit var message: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            setBackgroundColor(pageColor)
        }
        content.addView(label("MANA COMMUNICATION MANAGER", 21, textColor, true))
        content.addView(label(
            "Создавай черновики SMS и писем через установленные приложения. MANA только передаёт заполненный черновик; отправку всегда выполняешь ты.",
            13, mutedColor, false
        ), params(top = 8))
        recipient = field("Получатель: номер телефона или email", false)
        content.addView(recipient, params(height = 50, top = 16))
        subject = field("Тема письма (необязательно)", false)
        content.addView(subject, params(height = 50, top = 8))
        message = field("Текст сообщения", true)
        content.addView(message, params(height = 150, top = 8))
        content.addView(action("Создать черновик SMS") { composeSms() }, params(top = 12))
        content.addView(action("Создать черновик email") { composeEmail() }, params(top = 8))
        content.addView(action("Поделиться текстом через системное меню") { shareText() }, params(top = 8))
        content.addView(label(
            "Без SEND_SMS, READ_SMS и доступа к журналу звонков. Черновики не сохраняются в MANA и не отправляются автоматически.",
            11, mutedColor, false
        ), params(top = 14))
        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun composeSms() {
        val number = recipient.text.toString().trim()
        val body = message.text.toString()
        if (number.isBlank() || body.isBlank()) return showHint("Укажи номер и текст сообщения.")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .putExtra("sms_body", body)
        launchComposer(intent, "Нет приложения для создания SMS.")
    }

    private fun composeEmail() {
        val address = recipient.text.toString().trim()
        val body = message.text.toString()
        if (address.isBlank() || !address.contains("@") || body.isBlank()) {
            return showHint("Укажи корректный email и текст письма.")
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null))
            .putExtra(Intent.EXTRA_SUBJECT, subject.text.toString())
            .putExtra(Intent.EXTRA_TEXT, body)
        launchComposer(intent, "Нет приложения для создания email.")
    }

    private fun shareText() {
        val body = message.text.toString()
        if (body.isBlank()) return showHint("Сначала введи текст.")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, body)
        }
        try {
            startActivity(Intent.createChooser(intent, "Поделиться текстом"))
        } catch (_: Exception) {
            showHint("Нет приложения для передачи текста.")
        }
    }

    private fun launchComposer(intent: Intent, error: String) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            showHint(error)
        }
    }

    private fun showHint(value: String) {
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
    }

    private fun field(hintText: String, multiline: Boolean): EditText =
        EditText(this).apply {
            hint = hintText
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            textSize = 14f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(panelColor)
            if (multiline) {
                minLines = 4
                gravity = Gravity.TOP or Gravity.START
            } else {
                isSingleLine = true
            }
        }

    private fun label(value: String, size: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun action(value: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = value
            textSize = 12f
            setTextColor(textColor)
            setBackgroundColor(panelColor)
            setOnClickListener { onClick() }
        }

    private fun params(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (height == 50 || height == 150) dp(height) else height).apply {
            topMargin = dp(top)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
