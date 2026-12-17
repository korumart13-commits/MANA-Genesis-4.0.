package com.mana.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.runBlocking

/**
 * MANA Voice is an IME inside the single MANA APK.
 * Russian/English/Japanese layouts, number row, emoji/sticker panels,
 * local Brain translation and speech input; no second keyboard application.
 */
class ManaVoiceKeyboardService : InputMethodService() {
    private enum class Panel { LETTERS, EMOJI, STICKERS }

    private val raised = Color.argb(198, 16, 43, 80)
    private val accent = Color.rgb(84, 200, 245)
    private val keyTextColor = Color.rgb(234, 244, 255)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var languageIndex = 0
    private var translationIndex = 0
    private var shifted = false
    private var symbols = false
    private var panel = Panel.LETTERS
    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var keyboardRoot: LinearLayout

    override fun onCreateInputView(): View {
        keyboardRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(10), dp(7), dp(22))
            background = ManaKeyboardBackdropDrawable()
        }
        renderKeyboard()
        return keyboardRoot
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }

    private fun renderKeyboard() {
        if (!::keyboardRoot.isInitialized) return
        keyboardRoot.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "MANA"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(headerButton(languageLabel()) { cycleLanguage() })
        header.addView(headerButton("😊") { panel = if (panel == Panel.EMOJI) Panel.LETTERS else Panel.EMOJI; renderKeyboard() })
        header.addView(headerButton("Стикеры") { panel = if (panel == Panel.STICKERS) Panel.LETTERS else Panel.STICKERS; renderKeyboard() })
        header.addView(headerButton(translationLabel()) { translateBeforeCursor() })
        header.addView(headerButton("⚙") { openKeyboardSettings() })
        keyboardRoot.addView(header, LinearLayout.LayoutParams(-1, dp(38)))

        if (panel == Panel.EMOJI) {
            addKeyRows(listOf("😀 😃 😄 😁 😆 😅 😂 🙂 😉 😊", "😍 🥰 😘 😎 🤔 😴 😭 😡 🙏 👍", "❤️ 🧡 💛 💚 💙 💜 🔥 ✨ 🎉 🌸"))
            addBottomRow()
            return
        }
        if (panel == Panel.STICKERS) {
            addKeyRows(listOf("Привет!  Спасибо!  Отлично!", "Сейчас буду  Я рядом  До встречи", "❤️  👍  🔥  😂  ✨  🙏"))
            addBottomRow()
            return
        }

        addKeyRow("1234567890".map(Char::toString), dp(39))
        val rows = when {
            symbols -> listOf(
                listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")"),
                listOf("-", "_", "=", "+", "[", "]", "{", "}", "/", "\\"),
                listOf(";", ":", "'", "\"", ",", ".", "?", "!", "…")
            )
            languageIndex == 0 -> listOf(
                "йцукенгшщзх".map(Char::toString),
                "фывапролджэ".map(Char::toString),
                "ячсмитьбю".map(Char::toString)
            )
            languageIndex == 1 -> listOf(
                "qwertyuiop".map(Char::toString),
                "asdfghjkl".map(Char::toString),
                "zxcvbnm".map(Char::toString)
            )
            else -> listOf(
                "あかさたなはまやらわ".map(Char::toString),
                "いきしちにひみりをん".map(Char::toString),
                "うくすつぬふむゆよー".map(Char::toString)
            )
        }
        rows.forEach { row ->
            val display = if (shifted && languageIndex != 2 && !symbols) row.map(String::uppercase) else row
            addKeyRow(display, dp(42))
        }
        addBottomRow()
    }

    private fun addKeyRows(rows: List<String>) {
        rows.forEach { row ->
            val keys = row.split(Regex("\\s+")).filter(String::isNotBlank)
            addKeyRow(keys, dp(43))
        }
    }

    private fun addKeyRow(keys: List<String>, height: Int) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        keys.forEach { key ->
            val view = TextView(this).apply {
                text = key
                textSize = if (key.length > 2) 12f else 16f
                setTextColor(keyTextColor)
                gravity = Gravity.CENTER
                background = rounded(raised, 9)
                setOnClickListener {
                    when (key) {
                        "⌫" -> currentInputConnection?.deleteSurroundingText(1, 0)
                        "↵" -> sendEnter()
                        else -> commitKey(key)
                    }
                }
            }
            row.addView(view, LinearLayout.LayoutParams(0, height, 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
        keyboardRoot.addView(row, LinearLayout.LayoutParams(-1, height + dp(5)))
    }

    private fun addBottomRow() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        addBottomKey(row, "⇧", 1f) { shifted = !shifted; renderKeyboard() }
        addBottomKey(row, if (symbols) "АБВ" else "?123", 1.15f) {
            symbols = !symbols
            panel = Panel.LETTERS
            renderKeyboard()
        }
        addBottomKey(row, "🎙", 1f) { startVoiceInput() }
        addBottomKey(row, "Пробел", 3.2f) { currentInputConnection?.commitText(" ", 1) }
        addBottomKey(row, "⌫", 1f) { currentInputConnection?.deleteSurroundingText(1, 0) }
        addBottomKey(row, "↵", 1f) { sendEnter() }
        keyboardRoot.addView(row, LinearLayout.LayoutParams(-1, dp(44)).apply {
            topMargin = dp(4)
        })
    }

    private fun addBottomKey(parent: LinearLayout, title: String, weight: Float, click: () -> Unit) {
        val view = TextView(this).apply {
            text = title
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(keyTextColor)
            gravity = Gravity.CENTER
            background = rounded(Color.argb(205, 23, 68, 112), 9)
            setOnClickListener { click() }
        }
        parent.addView(view, LinearLayout.LayoutParams(0, dp(40), weight).apply {
            setMargins(dp(2), dp(1), dp(2), dp(1))
        })
    }

    private fun headerButton(title: String, click: () -> Unit): TextView =
        TextView(this).apply {
            text = title
            textSize = if (title.length > 4) 9f else 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(keyTextColor)
            gravity = Gravity.CENTER
            background = rounded(Color.argb(194, 20, 56, 94), 8)
            setPadding(dp(5), 0, dp(5), 0)
            setOnClickListener { click() }
            layoutParams = LinearLayout.LayoutParams(-2, dp(31)).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
        }

    private fun commitKey(value: String) {
        currentInputConnection?.commitText(value, 1)
        if (shifted && languageIndex != 2) {
            shifted = false
            renderKeyboard()
        }
    }

    private fun sendEnter() {
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    private fun cycleLanguage() {
        languageIndex = (languageIndex + 1) % 3
        symbols = false
        panel = Panel.LETTERS
        shifted = false
        renderKeyboard()
    }

    private fun languageLabel(): String = when (languageIndex) {
        0 -> "RU"
        1 -> "EN"
        else -> "あ"
    }

    private fun translationLabel(): String = when (translationIndex) {
        0 -> "⇄ EN"
        1 -> "⇄ JA"
        else -> "⇄ RU"
    }

    private fun translateBeforeCursor() {
        val connection = currentInputConnection ?: return
        val selected = connection.getSelectedText(0)?.toString()?.takeIf(String::isNotBlank)
        val before = if (selected == null) connection.getTextBeforeCursor(600, 0)?.toString().orEmpty() else ""
        val segment = selected ?: before.substringAfterLast('\n').takeLast(300).trim()
        if (segment.isBlank()) {
            toast("Выдели текст или введи фразу перед курсором.")
            return
        }
        val target = when (translationIndex) {
            0 -> "английский"
            1 -> "японский"
            else -> "русский"
        }
        translationIndex = (translationIndex + 1) % 3
        val runtime = ManaEngineProcessOwner.engineRuntime()
        if (runtime == null || ManaEngineProcessOwner.localModelRuntime()?.isReady() != true) {
            toast("Для перевода открой MANA и загрузи локальную модель.")
            renderKeyboard()
            return
        }
        toast("MANA переводит на $target…")
        Thread({
            val result = runCatching {
                runBlocking {
                    runtime.think(
                        text = "Переведи следующий текст на $target. Верни только перевод без пояснений:\n$segment",
                        allowCloud = false,
                        sensitive = false,
                        includePersonalMemory = false,
                        memoryQuery = ""
                    )
                }.text
            }
            mainHandler.post {
                result.onSuccess { translated ->
                    if (translated.isNotBlank() && currentInputConnection === connection) {
                        if (selected == null) connection.deleteSurroundingText(segment.length, 0)
                        connection.commitText(translated.trim(), 1)
                        toast("Перевод вставлен.")
                    } else if (currentInputConnection !== connection) {
                        toast("Поле ввода изменилось. Перевод не вставлен.")
                    } else {
                        toast("MANA не вернула перевод.")
                    }
                }.onFailure { error ->
                    toast("Перевод недоступен: ${error.message ?: "ошибка MANA"}")
                }
                renderKeyboard()
            }
        }, "MANA-Keyboard-Translate").start()
        renderKeyboard()
    }

    private fun startVoiceInput() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Разреши MANA доступ к микрофону в настройках приложения.")
            return
        }
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            toast("Офлайн-распознавание недоступно. Сетевой вариант можно включить только отдельно в MANA с подтверждением.")
            return
        }
        runCatching {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { toast("Слушаю…") }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { toast("Распознавание речи завершилось с ошибкой: $error") }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!spoken.isNullOrBlank()) currentInputConnection?.commitText(spoken, 1)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, when (languageIndex) {
                        0 -> "ru-RU"
                        1 -> "en-US"
                        else -> "ja-JP"
                    })
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                startListening(intent)
            }
        }.onFailure { error -> toast("Не удалось запустить микрофон: ${error.message}") }
    }

    private fun openKeyboardSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast("Открой системные настройки клавиатуры Android.") }
    }

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), Color.rgb(30, 82, 130))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
