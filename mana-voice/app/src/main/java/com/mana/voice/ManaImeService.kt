package com.mana.voice

import android.content.ClipDescription
import android.net.Uri
import android.graphics.BitmapFactory
import android.widget.Toast
import java.io.File
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import kotlin.math.floor

/**
 * Standalone MANA Voice IME. The compact 280dp design canvas is scaled to
 * a device-relative IME height (approximately half the screen minus 2cm).
 */
class ManaImeService : InputMethodService() {
    private var keyboard: ManaKeyboardView? = null
    private var speechRecognizer: SpeechRecognizer? = null

    private fun isSensitiveEditor(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return ManaInputPolicy.isSensitive(info.inputType, info.imeOptions)
    }

    private fun allowsAutoReplace(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return ManaInputPolicy.allowsAutoReplace(info.inputType, info.imeOptions)
    }

    fun startVoiceRecognition(languageTag: String) {
        if (isSensitiveEditor()) {
            Toast.makeText(this, "Голосовой ввод отключён для защищённого поля", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Разреши доступ к микрофону в приложении Mana Voice", Toast.LENGTH_LONG).show()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "На устройстве нет доступного сервиса распознавания речи", Toast.LENGTH_LONG).show()
            return
        }
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { Toast.makeText(this@ManaImeService, "Слушаю…", Toast.LENGTH_SHORT).show() }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        Toast.makeText(this@ManaImeService, "Не удалось распознать речь (код $error)", Toast.LENGTH_SHORT).show()
                    }
                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!spoken.isNullOrBlank()) currentInputConnection?.commitText(spoken, 1)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                recognizer.startListening(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось запустить голосовой ввод", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboard?.cancelPendingGestures()
        speechRecognizer?.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        keyboard?.cancelPendingGestures()
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }

    private fun desiredKeyboardHeightPx(): Int {
        val dm = resources.displayMetrics
        val screenDp = dm.heightPixels / dm.density
        val isLandscape = dm.widthPixels > dm.heightPixels

        // Landscape displays are short: cap the IME to the available height.
        // The 280dp layout canvas and touch coordinates use the same scale.
        if (isLandscape) {
            return (screenDp.coerceAtMost(314f) * dm.density).toInt()
        }

        // Portrait: preserve the 34dp bottom clearance and established keyboard dimensions.
        val artworkDp = (screenDp * 0.5f - 54f).coerceIn(270f, 360f)
        return ((artworkDp + 34f) * dm.density).toInt()
    }

    override fun onCreateInputView(): View =
        ManaKeyboardView().also {
            keyboard = it
            it.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, desiredKeyboardHeightPx()
            )
        }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        keyboard?.invalidate()
    }

    inner class ManaKeyboardView : View(this@ManaImeService) {
        private val d = resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val themeBitmaps by lazy { mapOf(
            R.drawable.mana_voice_wallpaper to BitmapFactory.decodeResource(resources, R.drawable.mana_voice_wallpaper),
            R.drawable.mana_infinity_wallpaper to BitmapFactory.decodeResource(resources, R.drawable.mana_infinity_wallpaper)
        ) }
        private val rowsRu = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        private val rowsEn = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val rowsJa = listOf("あかさたなはまやらわ", "いきしちにひみりをん", "うくすつぬふむゆるー")
        private val emoji = listOf(
            "😀","😂","🥹","😍","😘","😎",
            "😭","😡","🥰","🤔","🙄","😴",
            "❤️","🔥","👍","👎","🎉","✨",
            "🐱","🐶","🌸","💙","🙏","👏"
        )
        // User-imported sticker files are retained privately between app launches.
        private fun stickerFiles(): List<File> = File(filesDir, "stickers")
            .listFiles()?.filter { it.isFile && it.extension.lowercase() in setOf("png","jpg","jpeg","webp") }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()
        private var stickerPage = 0
        private var stickerTouchStartX = 0f
        private var stickerTouchStartY = 0f
        private val savedLanguage = getSharedPreferences("mana_voice", MODE_PRIVATE)
            .getString("input_language", "ru") ?: "ru"
        private var english = savedLanguage == "en"
        private var japanese = savedLanguage == "ja"
        private var autoReplaceEnabled = getSharedPreferences("mana_voice", MODE_PRIVATE)
            .getBoolean("auto_replace", true)
        private var shifted = false
        private var capsLocked = false
        private var lastShiftTapAt = 0L
        private var symbols = false
        private var symbolPage = 0
        private val longPressHandler = Handler(Looper.getMainLooper())
        private var downX = 0f
        private var downY = 0f
        private var longPressTriggered = false
        private var backspaceRepeating = false
        private var punctuationPicker = false
        private var punctuationPickerAwaitTap = false
        private val punctuationOptions = listOf(",", ";", ":", "!", "?", "…", "—", "(", ")")
        private val backspaceRepeat = object : Runnable {
            override fun run() {
                if (!backspaceRepeating) return
                deletePreviousWord()
                longPressHandler.postDelayed(this, 260L)
            }
        }
        private val longPressAction = Runnable {
            val logicalY = downY / currentScale()
            val logicalX = downX
            val w = width.toFloat()
            if (panelMode == 0 && logicalY in dp(175f)..dp(211f)) {
                // Match drawThirdRow(): keep long-press detection on the exact
                // visible Backspace key, including symbol-page layouts.
                val side = dp(3f); val gap = dp(2.8f)
                val row = currentRows()[2]
                val controlWeight = 1.35f
                val unit = (w - side * 2 - gap * (row.length + 1)) / (row.length + controlWeight * 2f)
                if (logicalX >= w - side - unit * controlWeight) {
                    longPressTriggered = true
                    backspaceRepeating = true
                    deletePreviousWord()
                    longPressHandler.postDelayed(backspaceRepeat, 420L)
                    return@Runnable
                }
            }
            if (logicalY <= dp(42f) && themeId == 2 && logicalX in (w * .55f)..(w * .74f)) {
                startVoiceRecognition(speechLanguageTag())
                longPressTriggered = true
                return@Runnable
            }
            if (logicalY <= dp(42f) && themeId == 1 && logicalX in (w * .515f)..(w * .675f)) {
                panelMode = 3
                val selected = currentInputConnection?.getSelectedText(0)?.toString().orEmpty()
                sourceWasSelected = selected.isNotBlank()
                selectedSourceText = if (sourceWasSelected) selected else currentInputConnection?.getTextBeforeCursor(300, 0)?.toString().orEmpty().takeLast(300)
                translationStatus = if (selectedSourceText.isBlank()) "Введи текст, затем нажми Переводчик" else "Выбери язык и нажми Перевести"
                translatedText = ""
                longPressTriggered = true
                invalidate()
                return@Runnable
            }
            if (panelMode == 0 && !symbols && !english && !japanese && logicalY in dp(90f)..dp(125f)) {
                // Match drawLetterRow(row = 0), preventing Ё long-press
                // from triggering on a neighboring letter at some screen widths.
                val chars = rowsRu[0]; val side = dp(3f); val gap = dp(2.8f)
                val kw = (w - side * 2 - gap * (chars.length - 1)) / chars.length
                if (floor((logicalX - side) / (kw + gap)).toInt() == 4) {
                    currentInputConnection?.commitText(if (shifted) "Ё" else "ё", 1)
                    shifted = false
                    longPressTriggered = true
                    invalidate()
                }
            }
            if (themeId == 1 && panelMode == 0 && logicalY in dp(219f)..dp(258f) &&
                logicalX in (w * .140f)..(w * .216f)) {
                punctuationPicker = true
                punctuationPickerAwaitTap = true
                longPressTriggered = true
                invalidate()
            }
        }
        private var panelMode = 0 // 0 keyboard, 1 emoji, 2 sticker pack, 3 translator
        private var translatorTarget = TranslateLanguage.RUSSIAN
        private var selectedSourceText = ""
        private var sourceWasSelected = false
        private var translatedText = ""
        private var translationStatus = "Выдели текст в сообщении и нажми Перевести"
        private var translating = false

        fun cancelPendingGestures() {
            longPressHandler.removeCallbacks(longPressAction)
            longPressHandler.removeCallbacks(backspaceRepeat)
            backspaceRepeating = false
            punctuationPickerAwaitTap = false
        }

        private fun dp(v: Float) = v * d
        private val themeId: Int
            get() = getSharedPreferences("mana_voice", MODE_PRIVATE).getInt("keyboard_theme", 1)

        private fun currentRows(): List<String> = when {
            symbols -> symbolRows()
            japanese -> rowsJa
            english -> rowsEn
            else -> rowsRu
        }

        private fun languageLabel(): String = when {
            japanese -> "日本"
            english -> "EN"
            else -> "RU"
        }

        private fun editorActionGlyph(): String {
            val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
            return when (action) {
                EditorInfo.IME_ACTION_GO -> "➜"
                EditorInfo.IME_ACTION_SEARCH -> "⌕"
                EditorInfo.IME_ACTION_SEND -> "➤"
                EditorInfo.IME_ACTION_NEXT -> "→"
                EditorInfo.IME_ACTION_DONE -> "✓"
                else -> "↵"
            }
        }

        private fun speechLanguageTag(): String = when {
            japanese -> "ja-JP"
            english -> "en-US"
            else -> "ru-RU"
        }

        private fun cycleLanguage() {
            when {
                japanese -> { japanese = false; english = false }
                english -> { english = false; japanese = true }
                else -> { english = true; japanese = false }
            }
            shifted = false
            capsLocked = false
            lastShiftTapAt = 0L
            getSharedPreferences("mana_voice", MODE_PRIVATE).edit()
                .putString("input_language", when {
                    japanese -> "ja"
                    english -> "en"
                    else -> "ru"
                }).apply()
            invalidate()
        }

        private fun toggleAutoReplace() {
            autoReplaceEnabled = !autoReplaceEnabled
            getSharedPreferences("mana_voice", MODE_PRIVATE).edit()
                .putBoolean("auto_replace", autoReplaceEnabled).apply()
            invalidate()
        }

        private fun commitSpace(input: InputConnection) {
            if (autoReplaceEnabled && !japanese && allowsAutoReplace()) {
                val before = input.getTextBeforeCursor(80, 0)?.toString().orEmpty()
                val word = Regex("[\\p{L}']+$").find(before)?.value
                if (!word.isNullOrBlank()) {
                    val corrected = ManaTextCorrection.correct(word, english)
                    if (corrected != null) {
                        input.deleteSurroundingText(word.length, 0)
                        input.commitText(corrected, 1)
                    }
                }
            }
            input.commitText(" ", 1)
        }

        private fun drawBitmapCover(c: Canvas, bitmap: Bitmap?, target: RectF, alpha: Int = 255) {
            if (bitmap == null || bitmap.isRecycled) return
            val sourceRatio = bitmap.width.toFloat() / bitmap.height
            val targetRatio = target.width() / target.height()
            val src = if (sourceRatio > targetRatio) { val cw = (bitmap.height * targetRatio).toInt().coerceAtLeast(1); val left = (bitmap.width - cw) / 2; Rect(left, 0, left + cw, bitmap.height) } else { val ch = (bitmap.width / targetRatio).toInt().coerceAtLeast(1); val top = (bitmap.height - ch) / 2; Rect(0, top, bitmap.width, top + ch) }
            p.shader = null; p.style = Paint.Style.FILL; p.alpha = alpha; c.drawBitmap(bitmap, src, target, p); p.alpha = 255
        }
        private fun drawImageFrame(c: Canvas, bitmap: Bitmap?, target: RectF, radius: Float) {
            val save = c.save(); val clip = Path().apply { addRoundRect(target, radius, radius, Path.Direction.CW) }; c.clipPath(clip)
            drawBitmapCover(c, bitmap, target); c.restoreToCount(save)
            p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.1f); p.color = Color.argb(210, 45, 165, 255)
            c.drawRoundRect(target, radius, radius, p); p.style = Paint.Style.FILL
        }
        private fun drawThemeBackdrop(c: Canvas, w: Float, h: Float) {
            val infinity = themeId == 2; c.drawColor(Color.rgb(2, 5, 17))
            val id = if (infinity) R.drawable.mana_infinity_wallpaper else R.drawable.mana_voice_wallpaper
            drawBitmapCover(c, themeBitmaps[id], RectF(0f, 0f, w, h), if (infinity) 188 else 172)
            p.shader = null; p.style = Paint.Style.FILL; p.color = Color.argb(if (infinity) 88 else 104, 0, 5, 22); c.drawRect(0f, 0f, w, h, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = dp(if (infinity) 1.7f else 1.1f); p.color = Color.argb(220, 0, 145, 255)
            c.drawRoundRect(RectF(dp(2f), dp(2f), w-dp(2f), h-dp(2f)), dp(12f), dp(12f), p); p.style = Paint.Style.FILL
        }
        private fun drawText(c: Canvas, value: String, x: Float, y: Float, size: Float,
                             color: Int = Color.WHITE) {
            p.shader = null
            p.style = Paint.Style.FILL
            p.alpha = 255
            p.color = color
            p.textAlign = Paint.Align.CENTER
            p.textSize = dp(size)
            p.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            c.drawText(value, x, y - (p.ascent() + p.descent()) / 2f, p)
        }

        private fun currentScale(): Float {
            val landscape = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
            val bottomClearance = dp(if (landscape) 8f else 34f)
            return ((height - bottomClearance) / dp(280f)).coerceIn(0.35f, 1.28f)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), desiredKeyboardHeightPx())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scale = currentScale()
            canvas.save()
            canvas.scale(1f, scale)
            val w = width.toFloat()
            val h = dp(280f)
            drawThemeBackdrop(canvas, w, h)
            drawToolbar(canvas, w)
            when (panelMode) {
                1 -> drawEmojiPanel(canvas, w)
                2 -> drawStickerPanel(canvas, w)
                3 -> drawTranslatorPanel(canvas, w)
                else -> drawKeys(canvas, w, h)
            }
            if (punctuationPicker && panelMode == 0) drawPunctuationPicker(canvas, w)
            canvas.restore()
        }

        private fun simpleKey(c: Canvas, rect: RectF, label: String, size: Float = 17f,
                              special: Boolean = false) {
            val second = themeId == 2
            val radius = dp(if (second) 9f else 7f)
            p.alpha = 255
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                if (second) Color.argb(if (special) 174 else 132, 8, 57, 118)
                else Color.argb(if (special) 160 else 112, 11, 61, 105),
                if (second) Color.argb(if (special) 112 else 76, 2, 17, 47)
                else Color.argb(if (special) 106 else 62, 3, 20, 45),
                Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, radius, radius, p)
            p.shader = null

            // Subtle cut-glass facets sit inside the existing key geometry.
            val saved = c.save()
            val glassClip = Path().apply {
                addRoundRect(rect, radius, radius, Path.Direction.CW)
            }
            c.clipPath(glassClip)
            p.style = Paint.Style.FILL
            p.color = Color.argb(if (second) 30 else 22, 72, 180, 255)
            val upperFacet = Path().apply {
                moveTo(rect.left + radius, rect.top + dp(1f))
                lineTo(rect.left + rect.width() * .46f, rect.top + dp(1f))
                lineTo(rect.left + rect.width() * .29f, rect.top + rect.height() * .42f)
                lineTo(rect.left + radius * .45f, rect.top + rect.height() * .30f)
                close()
            }
            c.drawPath(upperFacet, p)
            p.color = Color.argb(if (second) 24 else 17, 0, 126, 255)
            val lowerFacet = Path().apply {
                moveTo(rect.right - radius * .5f, rect.bottom - dp(1f))
                lineTo(rect.right - rect.width() * .12f, rect.bottom - dp(1f))
                lineTo(rect.right - dp(1f), rect.bottom - rect.height() * .38f)
                lineTo(rect.right - rect.width() * .34f, rect.bottom - rect.height() * .23f)
                close()
            }
            c.drawPath(lowerFacet, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(.65f)
            p.color = Color.argb(if (second) 95 else 70, 90, 190, 255)
            c.drawLine(rect.left + dp(3f), rect.top + rect.height() * .64f,
                rect.left + rect.width() * .27f, rect.top + dp(3f), p)
            c.drawLine(rect.right - rect.width() * .30f, rect.bottom - dp(3f),
                rect.right - dp(3f), rect.top + rect.height() * .48f, p)
            c.restoreToCount(saved)

            // Soft outer edge and a crisp cyan inner rim.
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(if (second) 2.6f else 2f)
            p.color = Color.argb(if (second) 75 else 55, 0, 145, 255)
            c.drawRoundRect(rect, radius, radius, p)
            p.strokeWidth = dp(if (second) 1.45f else 0.95f)
            p.color = if (second) Color.argb(235, 0, 158, 255) else Color.argb(205, 57, 169, 255)
            c.drawRoundRect(rect, radius, radius, p)
            // Thin glass highlight along the upper edge.
            p.strokeWidth = dp(.55f)
            p.color = Color.argb(if (second) 115 else 85, 190, 232, 255)
            c.drawLine(rect.left + radius * .7f, rect.top + dp(1.2f),
                rect.right - radius * .7f, rect.top + dp(1.2f), p)
            p.style = Paint.Style.FILL
            drawText(c, label, rect.centerX(), rect.centerY(), size,
                if (special) Color.rgb(111, 215, 255) else Color.rgb(239, 247, 255))
        }

        private fun drawToolbar(c: Canvas, w: Float) {
            if (themeId == 2) {
                // MANA Infinity: compact icon strip, mascot, center infinity mark,
                // sticker chip, language globe and settings.
                simpleKey(c, RectF(w*.012f, dp(4f), w*.075f, dp(39f)), "▦", 14f, true)
                drawImageFrame(c, themeBitmaps[R.drawable.mana_infinity_wallpaper],
                    RectF(w*.086f, dp(2f), w*.177f, dp(40f)), dp(8f))
                p.color = Color.argb(170, 104, 190, 245); p.strokeWidth = dp(1f)
                c.drawLine(w*.19f, dp(7f), w*.19f, dp(36f), p)
                simpleKey(c, RectF(w*.205f, dp(4f), w*.275f, dp(39f)), "⌨", 15f)
                simpleKey(c, RectF(w*.286f, dp(4f), w*.356f, dp(39f)), "🐱", 15f)
                simpleKey(c, RectF(w*.367f, dp(4f), w*.437f, dp(39f)), "文", 16f)
                simpleKey(c, RectF(w*.448f, dp(4f), w*.518f, dp(39f)), "☺", 16f)
                p.color = Color.argb(170, 104, 190, 245)
                c.drawLine(w*.535f, dp(7f), w*.535f, dp(36f), p)
                drawText(c, "∞", w*.595f, dp(20f), 31f, Color.rgb(40,190,255))
                drawText(c, "⚡", w*.655f, dp(19f), 21f, Color.rgb(72,200,255))
                drawText(c, "M A N A", w*.71f, dp(20f), 8f, Color.rgb(205,231,255))
                simpleKey(c, RectF(w*.755f, dp(4f), w*.866f, dp(39f)), "🐱 Стикеры", 8f, true)
                simpleKey(c, RectF(w*.875f, dp(4f), w*.937f, dp(39f)), "◎", 15f, true)
                simpleKey(c, RectF(w*.945f, dp(4f), w*.99f, dp(39f)), "⚙", 15f, true)
            } else {
                // MANA Voice: brand at left, clipboard and Auto Replace controls,
                // emoji/sticker controls, settings, and the character portrait.
                drawText(c, "∞", w*.075f, dp(21f), 29f, Color.rgb(36,190,255))
                drawText(c, "MANA Voice", w*.205f, dp(15f), 16f, Color.WHITE)
                drawText(c, "AI • Infinity • Your Assistant", w*.205f, dp(30f), 6f, Color.rgb(117,190,255))
                simpleKey(c, RectF(w*.375f, dp(4f), w*.505f, dp(39f)), "▤ Буфер", 8f, true)
                simpleKey(c, RectF(w*.515f, dp(4f), w*.675f, dp(39f)),
                    if (autoReplaceEnabled) "Aa Автозамена Вкл." else "Aa Автозамена Выкл.", 6.4f, autoReplaceEnabled)
                simpleKey(c, RectF(w*.685f, dp(4f), w*.745f, dp(39f)), "☺", 16f)
                simpleKey(c, RectF(w*.755f, dp(4f), w*.815f, dp(39f)), "🐱", 15f)
                simpleKey(c, RectF(w*.825f, dp(4f), w*.9f, dp(39f)), "⚙", 15f)
                drawImageFrame(c, themeBitmaps[R.drawable.mana_voice_wallpaper],
                    RectF(w*.915f, dp(1f), w*.995f, dp(41f)), dp(9f))
            }
        }

        // Three symbol layouts used by the ?123 key. Keep each row as a
        // string so the same renderer and hit-testing logic can handle it.
        private fun symbolRows(): List<String> = when (symbolPage) {
            0 -> listOf("@#$%&*-+()", "/\\'\":;!?", "=<>[]{}")
            1 -> listOf("€£¥¢§©®™°", "_\\|~`^•√π÷×", "±≤≥≠∞∫∑∆")
            else -> listOf("[]{}<>!?@#", "%^&*+=-/\\:", ";:'()_~")
        }

        private fun drawKeys(c: Canvas, w: Float, h: Float) {
            val rows = currentRows()
            val digits = "1234567890"
            val gap = dp(2.8f)
            val side = dp(3f)
            val kw = (w - side * 2 - gap * 9) / 10f
            digits.forEachIndexed { i, ch ->
                val x = side + i * (kw + gap)
                simpleKey(c, RectF(x, dp(52f), x + kw, dp(82f)), ch.toString(), 16f)
            }
            drawLetterRow(c, w, dp(90f), dp(35f), rows[0], 0)
            drawLetterRow(c, w, dp(133f), dp(35f), rows[1], 1)
            drawThirdRow(c, w, dp(175f), dp(36f), rows[2])
            drawBottomBar(c, w, h)
        }

        private fun drawLetterRow(c: Canvas, w: Float, y: Float, hh: Float, chars: String, row: Int) {
            val gap = dp(2.8f)
            val side = dp(if (row == 1) 5f else 3f)
            val kw = (w - side * 2 - gap * (chars.length - 1)) / chars.length
            chars.forEachIndexed { i, ch ->
                val x = side + i * (kw + gap)
                simpleKey(c, RectF(x, y, x + kw, y + hh),
                    if (shifted) ch.uppercaseChar().toString() else ch.toString(), 17f)
            }
        }

        private fun drawThirdRow(c: Canvas, w: Float, y: Float, hh: Float, chars: String) {
            val gap = dp(2.8f)
            val side = dp(3f)
            val controlWeight = 1.35f
            val unit = (w - side * 2 - gap * (chars.length + 1)) /
                (chars.length + controlWeight * 2f)
            var x = side
            simpleKey(c, RectF(x, y, x + unit * controlWeight, y + hh),
                if (capsLocked) "⇪" else "⇧", 16f, true)
            x += unit * controlWeight + gap
            chars.forEach { ch ->
                simpleKey(c, RectF(x, y, x + unit, y + hh),
                    if (shifted) ch.uppercaseChar().toString() else ch.toString(), 16f)
                x += unit + gap
            }
            simpleKey(c, RectF(x, y, x + unit * controlWeight, y + hh), "⌫", 16f, true)
        }

        private fun drawBottomBar(c: Canvas, w: Float, h: Float) {
            val y = dp(219f); val hh = dp(37f)
            fun r(l: Float, rr: Float) = RectF(w * l, y, w * rr, y + hh)
            simpleKey(c, r(.010f, .130f),
                if (!symbols) "?123" else when (symbolPage) { 0 -> "=\\<"; 1 -> "#+="; else -> "ABC" }, 12f, true)
            if (themeId == 2) {
                simpleKey(c, r(.140f, .225f), "☺", 20f)
                drawImageFrame(c, themeBitmaps[R.drawable.mana_infinity_wallpaper],
                    r(.235f, .315f), dp(7f))
                simpleKey(c, r(.325f, .680f), "∞  M A N A", 15f, true)
                simpleKey(c, r(.690f, .775f), languageLabel(), 13f, true)
                simpleKey(c, r(.785f, .875f), "文", 18f, true)
                simpleKey(c, r(.885f, .992f), editorActionGlyph(), 21f, true)
            } else {
                simpleKey(c, r(.140f, .216f), "◎", 17f, true)
                simpleKey(c, r(.229f, .303f), "☺", 20f)
                simpleKey(c, r(.313f, .590f), "∞  MANA Voice", 11f, true)
                val lang = r(.600f, .780f)
                simpleKey(c, lang, "RU     EN     日本", 9f, true)
                simpleKey(c, r(.790f, .868f), "🎙", 16f, true)
                simpleKey(c, r(.880f, .992f), editorActionGlyph(), 21f, true)
            }
        }

        private fun drawPunctuationPicker(c: Canvas, w: Float) {
            val side = dp(7f); val gap = dp(3f); val hh = dp(38f); val y = dp(174f)
            val kw = (w - side * 2 - gap * (punctuationOptions.size - 1)) / punctuationOptions.size
            punctuationOptions.forEachIndexed { i, symbol ->
                val x = side + i * (kw + gap)
                simpleKey(c, RectF(x, y, x + kw, y + hh), symbol, 17f)
            }
        }

        private fun drawEmojiPanel(c: Canvas, w: Float) {
            drawText(c, "Эмодзи", w * .5f, dp(48f), 13f)
            val cellW = w / 6f
            emoji.forEachIndexed { i, face ->
                val row = i / 6; val col = i % 6
                val x = col * cellW
                val y = dp(66f) + row * dp(51f)
                simpleKey(c, RectF(x + dp(3f), y, x + cellW - dp(3f), y + dp(45f)), face, 24f)
            }
        }

        private fun drawStickerPanel(c: Canvas, w: Float) {
            val files = stickerFiles()
            val pageSize = 12
            val pageCount = maxOf(1, (files.size + pageSize - 1) / pageSize)
            stickerPage = stickerPage.coerceIn(0, pageCount - 1)
            drawText(c, if (files.isEmpty()) "Добавь стикеры в приложении" else "Стикеры  ${stickerPage + 1}/$pageCount", w * .5f, dp(49f), 12f)
            if (files.isEmpty()) return
            val cellW = w / 4f
            files.drop(stickerPage * pageSize).take(pageSize).forEachIndexed { i, file ->
                val col = i % 4; val row = i / 4
                val x = col * cellW; val y = dp(70f) + row * dp(56f)
                val rect = RectF(x + dp(3f), y, x + cellW - dp(3f), y + dp(52f))
                simpleKey(c, rect, "", 12f)
                val bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 })
                if (bitmap != null) {
                    c.drawBitmap(bitmap, null, RectF(rect.left + dp(3f), rect.top + dp(3f),
                        rect.right - dp(3f), rect.bottom - dp(3f)), p)
                    bitmap.recycle()
                }
            }
        }

        private fun drawTranslatorPanel(c: Canvas, w: Float) {
            drawText(c, "Перевод", w * .5f, dp(48f), 14f)
            val targets = listOf(TranslateLanguage.RUSSIAN to "РУС", TranslateLanguage.ENGLISH to "ENG", TranslateLanguage.JAPANESE to "日本語")
            val gap = dp(6f); val side = dp(12f)
            val cellW = (w - side * 2 - gap * 2) / 3f
            targets.forEachIndexed { i, pair ->
                val x = side + i * (cellW + gap)
                simpleKey(c, RectF(x, dp(91f), x + cellW, dp(126f)), pair.second, 13f, translatorTarget == pair.first)
            }
            drawText(c, selectedSourceText.ifBlank { "Выдели или введи текст" }.take(54), w * .5f, dp(143f), 9f)
            drawText(c, translationStatus.take(60), w * .5f, dp(165f), 8f)
            val translate = RectF(w * .12f, dp(190f), w * .48f, dp(230f))
            val insert = RectF(w * .52f, dp(190f), w * .88f, dp(230f))
            simpleKey(c, translate, if (translating) "..." else "Перевести", 11f, true)
            simpleKey(c, insert, "Вставить", 11f, true)
            if (translatedText.isNotBlank()) drawText(c, translatedText.take(70), w * .5f, dp(248f), 8f)
        }

        private fun runTranslation() {
            if (translating) return
            if (selectedSourceText.isBlank()) {
                translationStatus = "Выдели текст в приложении перед переводом"
                invalidate()
                return
            }
            translating = true
            translatedText = ""
            translationStatus = "Определяю язык и загружаю модель…"
            invalidate()
            val sourceText = selectedSourceText
            val languageId = LanguageIdentification.getClient()
            languageId.identifyLanguage(sourceText)
                .addOnSuccessListener { tag ->
                    languageId.close()
                    val source = when {
                        tag.startsWith("ru") -> TranslateLanguage.RUSSIAN
                        tag.startsWith("en") -> TranslateLanguage.ENGLISH
                        tag.startsWith("ja") -> TranslateLanguage.JAPANESE
                        else -> null
                    }
                    if (source == null) {
                        translating = false
                        translationStatus = "Не удалось определить язык (нужен RU / EN / JA)"
                        invalidate()
                        return@addOnSuccessListener
                    }
                    if (source == translatorTarget) {
                        translating = false
                        translationStatus = "Исходный и целевой языки совпадают"
                        invalidate()
                        return@addOnSuccessListener
                    }
                    val translator = Translation.getClient(
                        TranslatorOptions.Builder().setSourceLanguage(source)
                            .setTargetLanguage(translatorTarget).build()
                    )
                    translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
                        .addOnSuccessListener {
                            translator.translate(sourceText)
                                .addOnSuccessListener { result ->
                                    translatedText = result
                                    translationStatus = "Готово: ${source.uppercase()} → ${translatorTarget.uppercase()}"
                                    translating = false
                                    translator.close()
                                    invalidate()
                                }
                                .addOnFailureListener { error ->
                                    translationStatus = "Ошибка перевода: ${error.localizedMessage ?: "попробуй ещё раз"}"
                                    translating = false
                                    translator.close()
                                    invalidate()
                                }
                        }
                        .addOnFailureListener { error ->
                            translationStatus = "Не удалось загрузить языковую модель"
                            translating = false
                            translator.close()
                            invalidate()
                        }
                }
                .addOnFailureListener {
                    languageId.close()
                    translating = false
                    translationStatus = "Не удалось определить язык"
                    invalidate()
                }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (punctuationPicker && punctuationPickerAwaitTap && event.action == MotionEvent.ACTION_UP) {
                punctuationPickerAwaitTap = false
                longPressTriggered = false
                return true
            }
            if (punctuationPicker && event.action == MotionEvent.ACTION_DOWN) {
                downX = event.x
                downY = event.y
                return true
            }
            if (punctuationPicker && event.action == MotionEvent.ACTION_UP) {
                val scale = currentScale()
                val logicalY = event.y / scale
                val side = dp(7f)
                val gap = dp(3f)
                val kw = (width - side * 2 - gap * (punctuationOptions.size - 1)) / punctuationOptions.size
                if (logicalY in dp(170f)..dp(218f) && event.x >= side && event.x <= width - side) {
                    val index = floor((event.x - side) / (kw + gap)).toInt().coerceIn(0, punctuationOptions.lastIndex)
                    currentInputConnection?.commitText(punctuationOptions[index], 1)
                }
                punctuationPicker = false
                invalidate()
                return true
            }
            if (panelMode == 2 && event.action == MotionEvent.ACTION_DOWN) {
                stickerTouchStartX = event.x
                stickerTouchStartY = event.y / currentScale()
                return true
            }
            if (panelMode == 2 && event.action == MotionEvent.ACTION_UP) {
                val dx = event.x - stickerTouchStartX
                val dy = event.y / currentScale() - stickerTouchStartY
                if (kotlin.math.abs(dx) > dp(35f) && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                    val pages = maxOf(1, (stickerFiles().size + 11) / 12)
                    stickerPage = (stickerPage + if (dx < 0) 1 else -1).coerceIn(0, pages - 1)
                    invalidate()
                    return true
                }
            }
            if (event.action == MotionEvent.ACTION_DOWN) {
                downX = event.x
                downY = event.y
                longPressTriggered = false
                longPressHandler.removeCallbacks(longPressAction)
                longPressHandler.postDelayed(longPressAction, 430L)
                return true
            }
            if (event.action == MotionEvent.ACTION_CANCEL) {
                longPressHandler.removeCallbacks(longPressAction)
                backspaceRepeating = false
                longPressHandler.removeCallbacks(backspaceRepeat)
                return true
            }
            if (event.action != MotionEvent.ACTION_UP) return true
            longPressHandler.removeCallbacks(longPressAction)
            backspaceRepeating = false
            longPressHandler.removeCallbacks(backspaceRepeat)
            if (longPressTriggered) {
                longPressTriggered = false
                return true
            }
            val x = event.x
            val y = event.y / currentScale()
            val w = width.toFloat()
            val input = currentInputConnection ?: return true

            // Swipe across the spacebar to change language; no duplicate globe key.
            val startY = downY / currentScale()
            val spaceLeft = if (themeId == 2) .325f else .313f
            val spaceRight = if (themeId == 2) .680f else .780f
            if (startY in dp(219f)..dp(258f) &&
                downX in (w * spaceLeft)..(w * spaceRight) &&
                kotlin.math.abs(x - downX) > dp(34f)) {
                cycleLanguage()
                return true
            }

            if (y <= dp(42f)) {
                if (themeId == 2) {
                    when {
                        x in (w * .012f)..(w * .075f) -> pasteClipboard(input)
                        x in (w * .205f)..(w * .275f) -> cycleLanguage()
                        x in (w * .286f)..(w * .356f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                        x in (w * .367f)..(w * .437f) -> {
                            if (panelMode != 3) {
                                val selected = input.getSelectedText(0)?.toString().orEmpty()
                                sourceWasSelected = selected.isNotBlank()
                                selectedSourceText = if (sourceWasSelected) selected else input.getTextBeforeCursor(300, 0)?.toString().orEmpty().takeLast(300)
                                translatedText = ""
                                translationStatus = if (selectedSourceText.isBlank()) "Введи текст, затем нажми Переводчик" else "Выбери язык и нажми Перевести"
                            }
                            panelMode = if (panelMode == 3) 0 else 3
                            invalidate()
                        }
                        x in (w * .448f)..(w * .518f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                        x in (w * .755f)..(w * .866f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                        x in (w * .875f)..(w * .937f) -> cycleLanguage()
                        x in (w * .945f)..(w * .99f) -> try {
                            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) { }
                    }
                } else {
                    when {
                        x in (w * .375f)..(w * .505f) -> pasteClipboard(input)
                        x in (w * .515f)..(w * .675f) -> toggleAutoReplace()
                        x in (w * .685f)..(w * .745f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                        x in (w * .755f)..(w * .815f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                        x in (w * .825f)..(w * .9f) -> try {
                            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) { }
                    }
                }
                return true
            }
            if (panelMode == 3) {
                val side = dp(12f)
                val gap = dp(6f)
                val cellW = (w - side * 2 - gap * 2) / 3f
                if (y in dp(91f)..dp(126f)) {
                    val index = floor((x - side) / (cellW + gap)).toInt().coerceIn(0, 2)
                    translatorTarget = listOf(TranslateLanguage.RUSSIAN, TranslateLanguage.ENGLISH, TranslateLanguage.JAPANESE)[index]
                    translatedText = ""
                    translationStatus = "Нажми Перевести"
                    invalidate()
                } else if (y in dp(191f)..dp(229f)) {
                    if (x < w * .5f) runTranslation()
                    else if (translatedText.isNotBlank()) {
                        if (!sourceWasSelected && selectedSourceText.isNotBlank()) {
                            input.deleteSurroundingText(selectedSourceText.length, 0)
                        }
                        input.commitText(translatedText, 1)
                        panelMode = 0
                        invalidate()
                    } else {
                        translationStatus = "Сначала выполни перевод"
                        invalidate()
                    }
                }
                return true
            }

            if (panelMode == 1 && y >= dp(62f)) {
                val col = floor(x / (w / 6f)).toInt().coerceIn(0, 5)
                val row = floor((y - dp(66f)) / dp(51f)).toInt().coerceIn(0, 3)
                val index = row * 6 + col
                if (index in emoji.indices) input.commitText(emoji[index], 1)
                return true
            }
            if (panelMode == 2 && y >= dp(60f)) {
                if (y >= dp(78f) && y < dp(244f)) {
                    val col = floor(x / (w / 4f)).toInt().coerceIn(0, 3)
                    val row = floor((y - dp(79f)) / dp(55f)).toInt().coerceIn(0, 2)
                    val index = stickerPage * 12 + row * 4 + col
                    val files = stickerFiles()
                    if (index in files.indices) sendSticker(input, files[index])
                }
                return true
            }

            if (y in dp(52f)..dp(81f)) {
                val chars = "1234567890".map { it.toString() }
                // Match the exact inset and gap geometry used by drawKeys().
                val side = dp(3f)
                val gap = dp(2.8f)
                val keyWidth = (w - side * 2 - gap * (chars.size - 1)) / chars.size
                val index = floor((x - side) / (keyWidth + gap))
                    .toInt().coerceIn(0, chars.lastIndex)
                input.commitText(chars[index], 1)
                return true
            }
            val rows = currentRows()
            when {
                y in dp(90f)..dp(125f) -> commitFromRow(input, x, rows[0], 0)
                y in dp(133f)..dp(168f) -> commitFromRow(input, x, rows[1], 1)
                y in dp(175f)..dp(211f) -> {
                    val side = dp(3f)
                    val gap = dp(2.8f)
                    val controlWeight = 1.35f
                    val unit = (w - side * 2 - gap * (rows[2].length + 1)) /
                        (rows[2].length + controlWeight * 2f)
                    val leftControlEnd = side + unit * controlWeight
                    val rightControlStart = w - side - unit * controlWeight
                    when {
                        x < leftControlEnd -> { handleShiftTap(); invalidate() }
                        x >= rightControlStart -> input.deleteSurroundingText(1, 0)
                        else -> {
                            val index = floor((x - leftControlEnd - gap) / (unit + gap))
                                .toInt().coerceIn(0, rows[2].lastIndex)
                            commitChar(input, rows[2][index])
                        }
                    }
                }
                y in dp(219f)..dp(258f) -> handleBottomBar(input, x, w)
            }
            return true
        }

        private fun commitFromRow(input: InputConnection, x: Float, chars: String, row: Int) {
            val side = dp(if (row == 1) 5f else 3f)
            val gap = dp(2.8f)
            val kw = (width - side * 2 - gap * (chars.length - 1)) / chars.length
            val index = floor((x - side) / (kw + gap)).toInt().coerceIn(0, chars.lastIndex)
            commitChar(input, chars[index])
        }

        /**
         * Gboard-style shift: one tap capitalizes the next character; two quick
         * taps lock uppercase until shift is tapped again.
         */
        private fun handleShiftTap() {
            val now = android.os.SystemClock.uptimeMillis()
            when {
                capsLocked -> {
                    capsLocked = false
                    shifted = false
                    lastShiftTapAt = 0L
                }
                shifted && lastShiftTapAt != 0L && now - lastShiftTapAt <= 450L -> {
                    capsLocked = true
                    shifted = true
                    lastShiftTapAt = 0L
                }
                else -> {
                    shifted = !shifted
                    lastShiftTapAt = if (shifted) now else 0L
                }
            }
        }

        private fun commitChar(input: InputConnection, ch: Char) {
            input.commitText(if (shifted) ch.uppercaseChar().toString() else ch.toString(), 1)
            if (shifted && !capsLocked) {
                shifted = false
                lastShiftTapAt = 0L
                invalidate()
            }
        }

        private fun deletePreviousWord() {
            val input = currentInputConnection ?: return
            val before = input.getTextBeforeCursor(500, 0)?.toString().orEmpty()
            if (before.isEmpty()) return
            var count = 0
            var index = before.length - 1
            while (index >= 0 && before[index].isWhitespace()) { count++; index-- }
            while (index >= 0 && (before[index].isLetterOrDigit() || before[index] == '_' || before[index] == '\'')) {
                count++; index--
            }
            if (count == 0) count = 1
            input.deleteSurroundingText(count, 0)
        }

        private fun handleBottomBar(input: InputConnection, x: Float, w: Float) {
            if (themeId == 2) {
                when {
                    x in (w * .010f)..(w * .130f) -> {
                        if (!symbols) { symbols = true; symbolPage = 0 }
                        else if (symbolPage < 2) symbolPage++ else { symbols = false; symbolPage = 0 }
                        invalidate()
                    }
                    x in (w * .140f)..(w * .225f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                    x in (w * .235f)..(w * .315f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                    x in (w * .325f)..(w * .680f) -> commitSpace(input)
                    x in (w * .690f)..(w * .775f) -> cycleLanguage()
                    x in (w * .785f)..(w * .875f) -> {
                        val selected = input.getSelectedText(0)?.toString().orEmpty()
                        sourceWasSelected = selected.isNotBlank()
                        selectedSourceText = if (sourceWasSelected) selected else input.getTextBeforeCursor(300, 0)?.toString().orEmpty().takeLast(300)
                        translatedText = ""
                        translationStatus = if (selectedSourceText.isBlank()) "Введи текст, затем нажми Переводчик" else "Выбери язык и нажми Перевести"
                        panelMode = if (panelMode == 3) 0 else 3
                        invalidate()
                    }
                    x in (w * .885f)..(w * .992f) -> {
                        val opts = currentInputEditorInfo?.imeOptions ?: 0
                        val action = opts and EditorInfo.IME_MASK_ACTION
                        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
                            input.performEditorAction(action) else input.commitText("\n", 1)
                    }
                }
                return
            }
            when {
                x in (w * .010f)..(w * .130f) -> {
                    if (!symbols) { symbols = true; symbolPage = 0 }
                    else if (symbolPage < 2) symbolPage++ else { symbols = false; symbolPage = 0 }
                    invalidate()
                }
                x in (w * .140f)..(w * .216f) -> cycleLanguage()
                x in (w * .229f)..(w * .303f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                x in (w * .313f)..(w * .590f) -> commitSpace(input)
                x in (w * .600f)..(w * .780f) -> cycleLanguage()
                x in (w * .790f)..(w * .868f) -> startVoiceRecognition(speechLanguageTag())
                x in (w * .880f)..(w * .992f) -> {
                    val opts = currentInputEditorInfo?.imeOptions ?: 0
                    val action = opts and EditorInfo.IME_MASK_ACTION
                    if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
                        input.performEditorAction(action) else input.commitText("\n", 1)
                }
            }
        }

        private fun sendSticker(input: InputConnection, file: File) {
            val editor = currentInputEditorInfo
            if (editor == null) {
                Toast.makeText(this@ManaImeService, "Нет активного поля ввода", Toast.LENGTH_SHORT).show()
                return
            }
            val supported = EditorInfoCompat.getContentMimeTypes(editor)
            val mime = when (file.extension.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            if (supported.none { it == mime || it == "image/*" }) {
                Toast.makeText(this@ManaImeService, "Это поле или приложение не принимает изображения. Попробуй чат с поддержкой стикеров.", Toast.LENGTH_LONG).show()
                return
            }
            try {
                val uri = Uri.parse("content://com.mana.voice.stickers/${Uri.encode(file.name)}")
                val description = ClipDescription(file.name, arrayOf(mime))
                val content = InputContentInfoCompat(uri, description, null)
                val sent = InputConnectionCompat.commitContent(
                    input, editor, content,
                    InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null
                )
                if (!sent) Toast.makeText(this@ManaImeService, "Приложение отклонило изображение", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this@ManaImeService, "Не удалось отправить стикер", Toast.LENGTH_SHORT).show()
            }
        }

        private fun pasteClipboard(input: InputConnection) {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val item = manager.primaryClip?.getItemAt(0) ?: return
            val value = item.coerceToText(this@ManaImeService)
            if (value != null) input.commitText(value, 1)
        }
    }
}