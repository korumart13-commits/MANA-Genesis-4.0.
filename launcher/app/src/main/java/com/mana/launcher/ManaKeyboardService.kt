package com.mana.launcher

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.widget.TextView

/** Optional local keyboard. Text and sticker sequences are inserted only into the focused field. */
class ManaKeyboardService : InputMethodService() {
    private val bg = Color.rgb(7, 20, 38)
    private val key = Color.rgb(16, 43, 80)
    private val accent = Color.rgb(23, 101, 168)
    private val ink = Color.rgb(234, 244, 255)
    private var stickersMode = false
    private var english = false
    private var shifted = true

    override fun onCreateInputView(): View = buildKeyboard()

    private fun buildKeyboard(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
            setBackgroundColor(bg)
        }
        val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        toolbar.addView(keyButton(if (stickersMode) "⌨" else "✦", accent) {
            stickersMode = !stickersMode
            setInputView(buildKeyboard())
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        toolbar.addView(keyButton(if (english) "EN / RU" else "RU / EN", key) {
            english = !english
            stickersMode = false
            setInputView(buildKeyboard())
        }, LinearLayout.LayoutParams(0, dp(40), 2f))
        toolbar.addView(keyButton("⌄", key) { requestHideSelf(0) },
            LinearLayout.LayoutParams(0, dp(40), 1f))
        root.addView(toolbar)
        if (stickersMode) {
            addStickerPacks(root)
            return root
        }
        val rows = if (english) listOf("qwertyuiop", "asdfghjkl", "⇧zxcvbnm⌫")
            else listOf("йцукенгшщзх", "фывапролджэ", "⇧ячсмитьбю⌫")
        rows.forEach { row ->
            val line = LinearLayout(this).apply { gravity = Gravity.CENTER }
            row.forEach { symbol ->
                val label = when (symbol) {
                    '⇧' -> "⇧"
                    '⌫' -> "⌫"
                    else -> if (shifted) symbol.uppercaseChar().toString() else symbol.toString()
                }
                line.addView(keyButton(label, if (symbol == '⇧' || symbol == '⌫') accent else key) {
                    when (symbol) {
                        '⇧' -> { shifted = !shifted; setInputView(buildKeyboard()) }
                        '⌫' -> currentInputConnection?.deleteSurroundingText(1, 0)
                        else -> {
                            currentInputConnection?.commitText(label, 1)
                            if (shifted) { shifted = false; setInputView(buildKeyboard()) }
                        }
                    }
                }, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                    setMargins(dp(1), dp(3), dp(1), dp(3))
                })
            }
            root.addView(line)
        }
        val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER }
        bottom.addView(keyButton("😊", accent) { stickersMode = true; setInputView(buildKeyboard()) },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        bottom.addView(keyButton("🌐", key) { switchToNextInputMethod(false) },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        bottom.addView(keyButton("Пробел", key) { currentInputConnection?.commitText(" ", 1) },
            LinearLayout.LayoutParams(0, dp(46), 4f))
        bottom.addView(keyButton("↵", accent) { sendEnter() },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(bottom)
        return root
    }

    private fun addStickerPacks(root: LinearLayout) {
        val packs = linkedMapOf(
            "MANA • сияние" to listOf("🌌", "🔷", "🦋", "⚡", "🌙", "💠", "✨", "🫧", "💙", "🪄"),
            "Эмоции" to listOf("😄", "🥰", "😂", "😭", "😎", "🤔", "🙃", "😴", "❤️", "🤗"),
            "Реакции" to listOf("👍", "👎", "🔥", "💯", "🎉", "👏", "🙏", "🤝", "💡", "🚀"),
            "Повседневные" to listOf("☕", "🍕", "🎮", "🐱", "🌸", "🌈", "⭐", "🎧", "📱", "🏡")
        )
        packs.forEach { (name, stickers) ->
            root.addView(TextView(this).apply {
                text = name
                setTextColor(Color.rgb(84, 200, 245))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(5), dp(6), dp(5), dp(2))
            })
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
            stickers.forEach { sticker ->
                row.addView(keyButton(sticker, key) {
                    currentInputConnection?.commitText(sticker, 1)
                }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            root.addView(row)
        }
    }

    private fun sendEnter() {
        val connection: InputConnection = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(0xff)
        if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
            action == android.view.inputmethod.EditorInfo.IME_ACTION_GO ||
            action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
            action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
            connection.performEditorAction(action)
        } else {
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun keyButton(label: String, color: Int, click: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = if (label.length > 2) 12f else 18f
            setTextColor(ink)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(8).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                click()
            }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
