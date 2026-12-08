package com.mana.launcher

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Owner-invoked, local-only contact directory. It never writes to the Contacts Provider. */
class ManaContactIntelligenceActivity : Activity() {
    private lateinit var directory: ManaContactIntelligence
    private lateinit var searchInput: EditText
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private val backgroundColor = Color.rgb(7, 20, 38)
    private val panelColor = Color.rgb(16, 43, 80)
    private val primaryText = Color.rgb(234, 244, 255)
    private val mutedText = Color.rgb(156, 182, 212)
    private val accent = Color.rgb(84, 200, 245)
    private val permissionRequestCode = 4120

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        directory = ManaContactIntelligence(this)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            setBackgroundColor(backgroundColor)
        }
        content.addView(text("MANA CONTACT INTELLIGENCE", 22, primaryText, true))
        content.addView(text(
            "Локальный поиск по сохранённым контактам. MANA не загружает имена, номера или адреса в облако и не изменяет телефонную книгу.",
            13, mutedText, false
        ), params(top = 8))
        status = text("Доступ к контактам ещё не предоставлен.", 12, accent, false)
        content.addView(status, params(top = 14))
        content.addView(action("Разрешить доступ к контактам") { requestContactPermission() }, params(top = 8))
        searchInput = EditText(this).apply {
            hint = "Имя, номер или часть номера"
            setTextColor(primaryText)
            setHintTextColor(mutedText)
            textSize = 15f
            singleLine = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(panelColor)
        }
        content.addView(searchInput, params(height = 50, top = 14))
        content.addView(action("Найти контакты") { performSearch() }, params(top = 8))
        content.addView(text("Результаты", 17, primaryText, true), params(top = 20))
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(results, params(top = 8))

        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (directory.hasPermission() && s?.length ?: 0 >= 2) performSearch()
                else if (s.isNullOrBlank()) showStatus("Введи имя или номер для поиска.")
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        updatePermissionStatus()
    }

    private fun requestContactPermission() {
        if (directory.hasPermission()) {
            updatePermissionStatus()
            return
        }
        requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), permissionRequestCode)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequestCode) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                updatePermissionStatus()
                performSearch()
            } else {
                showStatus("Доступ не предоставлен. Контакты остаются недоступны для MANA.")
            }
        }
    }

    private fun updatePermissionStatus() {
        showStatus(if (directory.hasPermission()) {
            "Доступ разрешён. Поиск выполняется только на этом устройстве."
        } else {
            "Доступ не предоставлен. Разрешение запрашивается только после твоего нажатия."
        })
    }

    private fun performSearch() {
        if (!directory.hasPermission()) {
            showStatus("Сначала нажми «Разрешить доступ к контактам».")
            return
        }
        val query = searchInput.text.toString().trim()
        if (query.length < 2) {
            showStatus("Введи минимум два символа.")
            return
        }
        results.removeAllViews()
        try {
            val matches = directory.search(query)
            if (matches.isEmpty()) {
                results.addView(text("Совпадений не найдено.", 13, mutedText, false))
                return
            }
            showStatus("Найдено контактов: ${matches.size}. Данные не сохраняются в MANA.")
            matches.forEach { match ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    setBackgroundColor(panelColor)
                }
                card.addView(text(match.displayName, 16, primaryText, true))
                if (match.phoneNumbers.isEmpty()) {
                    card.addView(text("Номер телефона не указан", 12, mutedText, false), params(top = 4))
                } else {
                    match.phoneNumbers.forEach { number ->
                        card.addView(text(number, 13, mutedText, false), params(top = 4))
                        card.addView(action("Копировать номер") { copyNumber(number) }, params(top = 4))
                    }
                }
                card.addView(action("Открыть в приложении Контакты") { openContact(match.contactId) }, params(top = 6))
                results.addView(card, params(top = 8))
            }
        } catch (error: SecurityException) {
            showStatus("Android не разрешил доступ к контактам.")
        } catch (error: Exception) {
            showStatus("Поиск не выполнен: ${error.message ?: "ошибка провайдера контактов"}")
        }
    }

    private fun openContact(contactId: Long) {
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId.toString())
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            showStatus("Не найдено приложение для просмотра контактов.")
        }
    }

    private fun copyNumber(number: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Номер контакта", number))
        Toast.makeText(this, "Номер скопирован", Toast.LENGTH_SHORT).show()
    }

    private fun showStatus(message: String) {
        status.text = message
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean): TextView =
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
            setTextColor(primaryText)
            setBackgroundColor(panelColor)
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }

    private fun params(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (height == 50) dp(height) else height).apply {
            topMargin = dp(top)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
