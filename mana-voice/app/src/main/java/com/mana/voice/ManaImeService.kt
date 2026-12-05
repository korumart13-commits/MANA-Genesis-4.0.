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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
import android.view.inputmethod.InputMethodManager
import kotlin.math.floor

/**
 * Standalone MANA Voice IME. The compact 280dp design canvas is scaled to
 * a device-relative IME height (approximately half the screen minus 2cm).
 */
class ManaImeService : InputMethodService() {
    private var keyboard: ManaKeyboardView? = null
    private var speechRecognizer: SpeechRecognizer? = null

    fun startVoiceRecognition(useEnglish: Boolean) {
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
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (useEnglish) "en-US" else "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                recognizer.startListening(intent)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось запустить голосовой ввод", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }

    private fun desiredKeyboardHeightPx(): Int {
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val heightDp = dm.heightPixels / dm.density
        val landscape = dm.widthPixels > dm.heightPixels
        val artworkDp = if (landscape) minOf(heightDp - 12f, widthDp / (1024f / 576f)) else widthDp / (1024f / 576f)
        return ((artworkDp.coerceAtLeast(190f) + if (landscape) 8f else 34f) * dm.density).toInt()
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
        private val wallpaper: Bitmap by lazy { ManaWallpaper.load(context) }
        private val keyboardReference: Bitmap by lazy { ManaWallpaper.loadKeyboardReference(context) }
        private val voiceReference: Bitmap by lazy { ManaWallpaper.loadVoiceReference(context) }
        private var voiceDesign = false
        private val bg = Color.rgb(3, 8, 24)
        private val panel = Color.rgb(5, 23, 53)
        private val silver = Color.rgb(117, 190, 255)
        private val ink = Color.rgb(180, 230, 255)
        private val keyText = Color.rgb(116, 214, 255)
        private val activeKeyText = Color.rgb(158, 238, 255)
        private val neon = Color.rgb(0, 153, 255)
        private val deepBlue = Color.rgb(4, 17, 43)
        private val rowsRu = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        private val rowsEn = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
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
        private var english = false
        private var shifted = false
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
                val row = if (symbols) symbolRows()[2] else (if (english) rowsEn else rowsRu)[2]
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
            if (panelMode == 0 && !symbols && !english && logicalY in dp(90f)..dp(125f)) {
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
            if (panelMode == 0 && logicalY in dp(219f)..dp(258f) &&
                logicalX in (w * 0.140f)..(w * 0.216f)) {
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

        private fun dp(v: Float) = v * d
        private fun drawText(c: Canvas, value: String, x: Float, y: Float, size: Float,
                             color: Int = ink) {
            p.shader = null
            p.style = Paint.Style.FILL
            p.color = color
            p.textAlign = Paint.Align.CENTER
            p.textSize = dp(size)
            p.typeface = android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.NORMAL
            )
            c.drawText(value, x, y - (p.ascent() + p.descent()) / 2f, p)
        }

        // Scale the complete artwork canvas to the real IME height. In
        // landscape the reserved strip is smaller because the display is short.
        // Drawing and touch hit-testing always use this same scale.
        private fun currentScale(): Float {
            val landscape = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
            val bottomClearance = dp(if (landscape) 8f else 34f)
            return ((height - bottomClearance) / dp(280f)).coerceIn(0.35f, 1.28f)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                desiredKeyboardHeightPx()
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            p.alpha = 255
            val scale = currentScale()
            canvas.save()
            canvas.scale(1f, scale)
            val w = width.toFloat()
            val h = dp(280f)
            if (panelMode == 0 && !symbols) {
                val reference = if (voiceDesign) voiceReference else keyboardReference
                val artworkWidth = minOf(w, h * scale * (1024f / 576f))
                val artworkLeft = (w - artworkWidth) / 2f
                p.isFilterBitmap = true
                p.alpha = 255
                canvas.drawBitmap(reference, null, RectF(artworkLeft, 0f, artworkLeft + artworkWidth, h), p)
            } else {
                canvas.drawColor(bg)
                p.shader = LinearGradient(0f, 0f, w, h, bg, panel, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, p)
                p.shader = null
                drawBackdrop(canvas, w, h)
                drawToolbar(canvas, w)
                when (panelMode) {
                    1 -> drawEmojiPanel(canvas, w)
                    2 -> drawStickerPanel(canvas, w)
                    3 -> drawTranslatorPanel(canvas, w)
                    else -> drawKeys(canvas, w, h)
                }
            }
            if (punctuationPicker && panelMode == 0) drawPunctuationPicker(canvas, w)
            canvas.restore()
        }

        private fun drawBackdrop(c: Canvas, w: Float, h: Float) {
            p.alpha = 255
            // Keep the character artwork visible through the translucent glass keys.
            val area = Rect(0, dp(42f).toInt(), w.toInt(), h.toInt())
            p.alpha = 255
            p.isFilterBitmap = true
            // Crop to the keyboard's wide viewport without stretching the portrait.
            val bitmapWidth = wallpaper.width.toFloat()
            val bitmapHeight = wallpaper.height.toFloat()
            val targetRatio = area.width().toFloat() / area.height().toFloat()
            val bitmapRatio = bitmapWidth / bitmapHeight
            val source = if (bitmapRatio > targetRatio) {
                val cropWidth = bitmapHeight * targetRatio
                val left = ((bitmapWidth - cropWidth) * 0.5f).toInt()
                Rect(left, 0, (left + cropWidth).toInt(), wallpaper.height)
            } else {
                val cropHeight = bitmapWidth / targetRatio
                val top = ((bitmapHeight - cropHeight) * 0.32f).toInt()
                Rect(0, top, wallpaper.width, (top + cropHeight).toInt())
            }
            c.drawBitmap(wallpaper, source, area, p)
            p.alpha = 255
            // Keep the supplied character artwork clearly visible beneath the glass keys.
            p.shader = LinearGradient(
                0f, area.top.toFloat(), 0f, area.bottom.toFloat(),
                Color.argb(22, 1, 8, 28), Color.argb(42, 0, 5, 22),
                Shader.TileMode.CLAMP
            )
            c.drawRect(area, p)
            p.shader = null
            // A restrained blue haze echoes the supplied reference without covering the portrait.
            p.style = Paint.Style.FILL
            p.color = Color.argb(24, 0, 132, 255)
            c.drawOval(RectF(w * 0.05f, dp(72f), w * 0.95f, dp(250f)), p)
        }

        private fun drawToolbar(c: Canvas, w: Float) {
            p.alpha = 255
            val header = RectF(dp(2f), dp(2f), w - dp(2f), dp(41f))
            p.shader = LinearGradient(
                0f, header.top, 0f, header.bottom,
                Color.argb(226, 0, 7, 23), Color.argb(210, 0, 3, 14),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(header, dp(10f), dp(10f), p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.1f)
            p.color = Color.argb(185, 0, 132, 255)
            c.drawRoundRect(header, dp(10f), dp(10f), p)
            p.style = Paint.Style.FILL

            fun button(left: Float, right: Float, selected: Boolean = false): RectF {
                p.alpha = 255
                val r = RectF(w * left, dp(5f), w * right, dp(37f))
                p.shader = LinearGradient(
                    r.left, r.top, r.right, r.bottom,
                    Color.argb(if (selected) 128 else 88, 8, 42, 91),
                    Color.argb(78, 0, 5, 20), Shader.TileMode.CLAMP
                )
                c.drawRoundRect(r, dp(9f), dp(9f), p)
                p.shader = null
                p.style = Paint.Style.STROKE
                p.strokeWidth = dp(1.05f)
                p.color = if (selected) Color.rgb(0, 195, 255) else Color.rgb(38, 133, 220)
                c.drawRoundRect(r, dp(9f), dp(9f), p)
                p.style = Paint.Style.FILL
                return r
            }

            // Compact MANA toolbar: clipboard, keyboard switch, stickers, translator,
            // emoji and language controls. No generic Android suggestion strip.
            val clipboard = button(0.012f, 0.075f)
            drawClipboardIcon(c, clipboard.centerX(), clipboard.centerY())

            val keyboardButton = button(0.084f, 0.147f)
            drawText(c, "▦", keyboardButton.centerX(), keyboardButton.centerY(), 22f, ink)

            val stickerButton = button(0.156f, 0.219f, panelMode == 2)
            drawCatIcon(c, stickerButton.centerX(), stickerButton.centerY())

            val translateButton = button(0.228f, 0.291f, panelMode == 3)
            drawText(c, "文A", translateButton.centerX(), translateButton.centerY(), 14f, Color.rgb(195, 232, 255))

            val emojiButton = button(0.300f, 0.363f, panelMode == 1)
            drawText(c, "☺", emojiButton.centerX(), emojiButton.centerY(), 22f, ink)

            val languageButton = button(0.372f, 0.435f)
            drawGlobeIcon(c, languageButton.centerX(), languageButton.centerY())
            drawText(c, if (english) "EN" else "RU", languageButton.centerX(), dp(35f), 5.5f, silver)

            // Infinity crossed by lightning sits immediately to the left of the MANA wordmark.
            drawManaMark(c, w * 0.565f, dp(21f), dp(10f))
            drawText(c, "MANA", w * 0.705f, dp(21f), 17f, Color.rgb(95, 202, 255))
            drawText(c, "VOICE  •  GENESIS 4.0", w * 0.705f, dp(32f), 5.8f, silver)

            val settings = button(0.925f, 0.988f)
            drawText(c, "⚙", settings.centerX(), settings.centerY(), 21f, ink)
        }

        private fun outline(c: Canvas, r: RectF) {
            // Thin luminous rim + a soft outer halo: glass, not a solid neon button.
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(6f)
            p.color = Color.argb(25, 0, 164, 255)
            c.drawRoundRect(r, dp(10f), dp(10f), p)
            p.strokeWidth = dp(1.15f)
            p.color = Color.argb(205, 54, 166, 255)
            c.drawRoundRect(r, dp(10f), dp(10f), p)
            p.strokeWidth = dp(0.65f)
            p.color = Color.argb(105, 208, 237, 255)
            val inner = RectF(r.left + dp(1.7f), r.top + dp(1.7f), r.right - dp(1.7f), r.bottom - dp(1.7f))
            c.drawRoundRect(inner, dp(8.2f), dp(8.2f), p)
            p.style = Paint.Style.FILL
        }

        private fun key(c: Canvas, x: Float, y: Float, ww: Float, hh: Float,
                        label: String, active: Boolean = false, size: Float = 17f) {
            // Reset inherited Paint alpha before applying the glass gradient.
            p.alpha = 255
            val r = RectF(x, y, x + ww, y + hh)
            p.shader = LinearGradient(
                x, y, x, y + hh,
                if (active) Color.argb(190, 12, 76, 126) else Color.argb(166, 7, 29, 56),
                if (active) Color.argb(178, 3, 25, 55) else Color.argb(150, 2, 12, 31),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(r, dp(10f), dp(10f), p)
            p.shader = null
            // Narrow glass reflection at the top of every keycap.
            // Raised lower shadow and a brighter bevel make the glass caps feel tactile.
            p.color = Color.argb(112, 0, 2, 12)
            c.drawRoundRect(RectF(r.left + dp(1f), r.top + dp(2.6f),
                r.right + dp(1f), r.bottom + dp(3f)), dp(10f), dp(10f), p)
            p.color = Color.argb(48, 174, 222, 255)
            c.drawRoundRect(
                RectF(r.left + dp(4f), r.top + dp(2f), r.right - dp(4f), r.top + dp(4f)),
                dp(2f), dp(2f), p
            )
            outline(c, r)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(0.8f)
            p.color = Color.argb(92, 0, 205, 255)
            c.drawLine(r.left + dp(7f), r.bottom - dp(3f), r.right - dp(7f), r.bottom - dp(3f), p)
            p.style = Paint.Style.FILL
            drawText(c, label, r.centerX(), r.centerY(), size,
                if (active) activeKeyText else keyText)
        }

        // The numeric row is drawn separately; these are the three rows below it.
        private fun symbolRows(): List<String> = when (symbolPage) {
            0 -> listOf("@#$%&-+()=", "*/:;!?'\"", "[]{}<>^~`")
            1 -> listOf("€£¥¢§©®™₽", "_\\|•·…—", "±×÷≈≠≤≥°")
            else -> listOf("°′″¿¡§¶※¤", "→←↑↓↔✓✕★☆", "©®™℃℉‰√∑∞")
        }

        private fun drawKeys(c: Canvas, w: Float, h: Float) {
            val rows = if (symbols) symbolRows() else if (english) rowsEn else rowsRu
            val labels = "1234567890".map { it.toString() }
            val gap = dp(2.8f)
            val side = dp(3f)
            val kw = (w - side * 2 - gap * (labels.size - 1)) / labels.size
            labels.forEachIndexed { i, label -> key(c, side + i * (kw + gap), dp(52f), kw, dp(30f), label, false, 18f) }
            drawLetterRow(c, w, dp(90f), dp(35f), rows[0], 0)
            drawLetterRow(c, w, dp(133f), dp(35f), rows[1], 1)
            drawThirdRow(c, w, dp(175f), dp(36f), rows[2])
            drawBottomBar(c, w, h)
        }

        private fun drawLetterRow(c: Canvas, w: Float, y: Float, hh: Float,
                                  chars: String, row: Int) {
            val gap = dp(2.8f)
            val side = dp(if (row == 1) 5f else 3f)
            val kw = (w - side * 2 - gap * (chars.length - 1)) / chars.length
            chars.forEachIndexed { i, ch ->
                key(c, side + i * (kw + gap), y, kw, hh,
                    if (shifted) ch.uppercaseChar().toString() else ch.toString())
            }
        }

        private fun drawThirdRow(c: Canvas, w: Float, y: Float, hh: Float, chars: String) {
            val gap = dp(2.8f)
            val side = dp(3f)
            val controlWeight = 1.35f
            val unit = (w - side * 2 - gap * (chars.length + 1)) /
                (chars.length + controlWeight * 2f)
            var x = side
            key(c, x, y, unit * controlWeight, hh, "⇧", true)
            x += unit * controlWeight + gap
            chars.forEach { ch ->
                key(c, x, y, unit, hh,
                    if (shifted) ch.uppercaseChar().toString() else ch.toString())
                x += unit + gap
            }
            key(c, x, y, unit * controlWeight, hh, "⌫", true)
        }

        private fun drawBottomBar(c: Canvas, w: Float, h: Float) {
            val y = dp(219f)
            val hh = dp(37f)
            val r123 = RectF(w * 0.010f, y, w * 0.130f, y + hh)
            val rDot = RectF(w * 0.140f, y, w * 0.216f, y + hh)
            val rEmoji = RectF(w * 0.229f, y, w * 0.303f, y + hh)
            // The center is one broad spacebar. Translation is kept in the top toolbar only.
            val rMana = RectF(w * 0.313f, y, w * 0.780f, y + hh)
            val rMic = RectF(w * 0.790f, y, w * 0.868f, y + hh)
            val rEnter = RectF(w * 0.880f, y, w * 0.992f, y + hh)

            key(c, r123.left, r123.top, r123.width(), hh,
                if (!symbols) "?123" else when (symbolPage) { 0 -> "=\\<"; 1 -> "#+="; else -> "ABC" },
                true, 16f)
            key(c, rDot.left, rDot.top, rDot.width(), hh, ".", false, 23f)
            key(c, rEmoji.left, rEmoji.top, rEmoji.width(), hh, "☺", false, 22f)

            // One uninterrupted blank spacebar: no logo, no EN/RU button, no extra label.
            p.alpha = 255
            p.shader = LinearGradient(rMana.left, rMana.top, rMana.left, rMana.bottom,
                Color.argb(88, 5, 43, 76), Color.argb(48, 0, 8, 25), Shader.TileMode.CLAMP)
            c.drawRoundRect(rMana, dp(10f), dp(10f), p)
            p.shader = null
            outline(c, rMana)

            key(c, rMic.left, rMic.top, rMic.width(), hh, "", false, 19f)
            drawMicrophoneIcon(c, rMic.centerX(), rMic.centerY())
            key(c, rEnter.left, rEnter.top, rEnter.width(), hh, "↵", true, 27f)

            // Thin lower status rail from the reference, beneath the action keys.
            p.style = Paint.Style.FILL
            p.color = Color.argb(190, 0, 165, 255)
            c.drawRect(dp(4f), dp(262f), w - dp(4f), dp(262.7f), p)
            drawText(c, "⌄", w * 0.045f, dp(272f), 17f, ink)
            drawText(c, "MANA Genesis 4.0", w * 0.235f, dp(272f), 8.2f, Color.rgb(55, 169, 255))
            drawText(c, "Вместе с тобой  ♡", w * 0.775f, dp(272f), 8.2f, Color.rgb(55, 169, 255))
            drawText(c, "▮▮▮", w * 0.96f, dp(272f), 8f, Color.rgb(55, 169, 255))
        }

        private fun drawManaMark(c: Canvas, cx: Float, cy: Float, radius: Float) {
            val loop = Path().apply {
                moveTo(cx, cy)
                cubicTo(cx - radius * 0.48f, cy - radius * 0.82f,
                    cx - radius * 1.28f, cy - radius * 0.82f,
                    cx - radius * 1.28f, cy)
                cubicTo(cx - radius * 1.28f, cy + radius * 0.82f,
                    cx - radius * 0.48f, cy + radius * 0.82f, cx, cy)
                cubicTo(cx + radius * 0.48f, cy - radius * 0.82f,
                    cx + radius * 1.28f, cy - radius * 0.82f,
                    cx + radius * 1.28f, cy)
                cubicTo(cx + radius * 1.28f, cy + radius * 0.82f,
                    cx + radius * 0.48f, cy + radius * 0.82f, cx, cy)
            }
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = Color.argb(52, 0, 174, 255)
            p.strokeWidth = dp(5.2f)
            c.drawPath(loop, p)
            p.color = Color.rgb(0, 177, 255)
            p.strokeWidth = dp(2.1f)
            c.drawPath(loop, p)

            // Make the lightning a bold, unmistakable part of the monogram.
            // Its wider zig-zag must remain legible at the compact toolbar size.
            val bolt = Path().apply {
                moveTo(cx - radius * 0.42f, cy - radius * 1.02f)
                lineTo(cx + radius * 0.18f, cy - radius * 0.20f)
                lineTo(cx - radius * 0.10f, cy - radius * 0.08f)
                lineTo(cx + radius * 0.40f, cy + radius * 1.02f)
                lineTo(cx - radius * 0.16f, cy + radius * 0.18f)
                lineTo(cx + radius * 0.12f, cy + radius * 0.04f)
                close()
            }
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.strokeWidth = dp(2.4f)
            p.color = Color.argb(185, 0, 190, 255)
            c.drawPath(bolt, p)
            p.style = Paint.Style.FILL
            p.color = Color.rgb(207, 246, 255)
            c.drawPath(bolt, p)
            p.style = Paint.Style.FILL
        }

        private fun drawClipboardIcon(c: Canvas, cx: Float, cy: Float) {
            val r = dp(7f)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.5f)
            p.strokeJoin = Paint.Join.ROUND
            p.color = ink
            val body = RectF(cx - r * 0.78f, cy - r * 0.82f, cx + r * 0.78f, cy + r)
            c.drawRoundRect(body, dp(2f), dp(2f), p)
            val clasp = RectF(cx - r * 0.38f, cy - r * 1.15f, cx + r * 0.38f, cy - r * 0.58f)
            c.drawRoundRect(clasp, dp(2f), dp(2f), p)
            c.drawLine(cx - r * 0.42f, cy - r * 0.24f, cx + r * 0.42f, cy - r * 0.24f, p)
            c.drawLine(cx - r * 0.42f, cy + r * 0.20f, cx + r * 0.42f, cy + r * 0.20f, p)
            c.drawLine(cx - r * 0.42f, cy + r * 0.62f, cx + r * 0.25f, cy + r * 0.62f, p)
            p.style = Paint.Style.FILL
        }

        private fun drawCatIcon(c: Canvas, cx: Float, cy: Float) {
            val r = dp(8f)
            val face = Path().apply {
                moveTo(cx - r, cy - r * 0.18f)
                lineTo(cx - r, cy - r)
                lineTo(cx - r * 0.24f, cy - r * 0.58f)
                quadTo(cx, cy - r * 0.72f, cx + r * 0.24f, cy - r * 0.58f)
                lineTo(cx + r, cy - r)
                lineTo(cx + r, cy - r * 0.18f)
                cubicTo(cx + r, cy + r * 0.58f, cx + r * 0.42f, cy + r, cx, cy + r)
                cubicTo(cx - r * 0.42f, cy + r, cx - r, cy + r * 0.58f, cx - r, cy - r * 0.18f)
                close()
            }
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.5f)
            p.strokeJoin = Paint.Join.ROUND
            p.strokeCap = Paint.Cap.ROUND
            p.color = ink
            c.drawPath(face, p)
            p.style = Paint.Style.FILL
            c.drawCircle(cx - r * 0.34f, cy + r * 0.12f, dp(1f), p)
            c.drawCircle(cx + r * 0.34f, cy + r * 0.12f, dp(1f), p)
            val nose = Path().apply {
                moveTo(cx - dp(1.1f), cy + r * 0.42f)
                lineTo(cx + dp(1.1f), cy + r * 0.42f)
                lineTo(cx, cy + r * 0.62f)
                close()
            }
            c.drawPath(nose, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(0.9f)
            c.drawLine(cx, cy + r * 0.62f, cx, cy + r * 0.78f, p)
            c.drawLine(cx - r * 0.18f, cy + r * 0.70f, cx - r * 0.46f, cy + r * 0.58f, p)
            c.drawLine(cx + r * 0.18f, cy + r * 0.70f, cx + r * 0.46f, cy + r * 0.58f, p)
            p.style = Paint.Style.FILL
        }

        private fun drawGlobeIcon(c: Canvas, cx: Float, cy: Float) {
            val r = dp(8f)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.35f)
            p.color = ink
            c.drawCircle(cx, cy, r, p)
            c.drawOval(RectF(cx - r * 0.42f, cy - r, cx + r * 0.42f, cy + r), p)
            c.drawLine(cx - r, cy, cx + r, cy, p)
            c.drawArc(RectF(cx - r, cy - r * 0.48f, cx + r, cy + r * 0.48f), 0f, 180f, false, p)
            c.drawArc(RectF(cx - r, cy - r * 0.48f, cx + r, cy + r * 0.48f), 180f, 180f, false, p)
            p.style = Paint.Style.FILL
        }

        private fun drawMicrophoneIcon(c: Canvas, cx: Float, cy: Float) {
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.7f)
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = ink
            val capsule = RectF(cx - dp(3.2f), cy - dp(9f), cx + dp(3.2f), cy + dp(3f))
            c.drawRoundRect(capsule, dp(4f), dp(4f), p)
            val arc = RectF(cx - dp(7f), cy - dp(5f), cx + dp(7f), cy + dp(8f))
            c.drawArc(arc, 0f, 180f, false, p)
            c.drawLine(cx, cy + dp(8f), cx, cy + dp(11f), p)
            c.drawLine(cx - dp(4f), cy + dp(11f), cx + dp(4f), cy + dp(11f), p)
            p.style = Paint.Style.FILL
        }

        private fun drawPunctuationPicker(c: Canvas, w: Float) {
            val side = dp(7f)
            val gap = dp(3f)
            val hh = dp(38f)
            val y = dp(174f)
            val kw = (w - side * 2 - gap * (punctuationOptions.size - 1)) / punctuationOptions.size
            val panelRect = RectF(side - dp(3f), y - dp(4f), w - side + dp(3f), y + hh + dp(4f))
            p.color = Color.argb(238, 1, 12, 34)
            c.drawRoundRect(panelRect, dp(10f), dp(10f), p)
            outline(c, panelRect)
            punctuationOptions.forEachIndexed { index, symbol ->
                key(c, side + index * (kw + gap), y, kw, hh, symbol, false, 18f)
            }
        }

        private fun drawEmojiPanel(c: Canvas, w: Float) {
            drawText(c, "ЭМОДЗИ", w * 0.5f, dp(52f), 10f, silver)
            val cols = 6
            val cellW = w / cols
            emoji.forEachIndexed { i, face ->
                val row = i / cols
                val col = i % cols
                val r = RectF(col * cellW + dp(3f), dp(66f) + row * dp(51f),
                    (col + 1) * cellW - dp(3f), dp(111f) + row * dp(51f))
                p.color = Color.argb(185, 5, 29, 68)
                c.drawRoundRect(r, dp(9f), dp(9f), p)
                drawText(c, face, r.centerX(), r.centerY(), 25f)
            }
        }

        private fun drawStickerPanel(c: Canvas, w: Float) {
            val files = stickerFiles()
            val pageSize = 12
            val pageCount = maxOf(1, (files.size + pageSize - 1) / pageSize)
            stickerPage = stickerPage.coerceIn(0, pageCount - 1)
            drawText(c, "СТИКЕРЫ MANA", w * 0.5f, dp(51f), 10f, silver)
            drawText(c, if (files.isEmpty()) "Нет добавленных изображений" else
                files.size.toString() + " стикеров • " + (stickerPage + 1) + "/" + pageCount, w * 0.5f, dp(68f), 8f, silver)
            if (files.isEmpty()) {
                drawText(c, "Открой приложение Mana Voice", w * 0.5f, dp(130f), 11f, ink)
                drawText(c, "и добавь ZIP-пак с PNG / JPG / WebP", w * 0.5f, dp(151f), 9f, silver)
                return
            }
            val cols = 4
            val cellW = w / cols
            val visible = files.drop(stickerPage * pageSize).take(pageSize)
            visible.forEachIndexed { i, file ->
                val col = i % cols
                val row = i / cols
                val r = RectF(col * cellW + dp(3f), dp(79f) + row * dp(55f),
                    (col + 1) * cellW - dp(3f), dp(130f) + row * dp(55f))
                p.color = Color.argb(190, 5, 28, 65)
                c.drawRoundRect(r, dp(8f), dp(8f), p)
                outline(c, r)
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts)
                if (bitmap != null) {
                    c.drawBitmap(bitmap, null, RectF(r.left + dp(3f), r.top + dp(3f), r.right - dp(3f), r.bottom - dp(3f)), p)
                    bitmap.recycle()
                }
            }
            drawText(c, "Проведи влево или вправо для других страниц", w * 0.5f, dp(254f), 8f, silver)
        }

        private fun drawTranslatorPanel(c: Canvas, w: Float) {
            drawText(c, "MANA TRANSLATOR", w * 0.5f, dp(58f), 12f, Color.rgb(90, 205, 255))
            drawText(c, "Перевод между русским, английским и японским", w * 0.5f, dp(78f), 8f, silver)
            val targets = listOf(TranslateLanguage.RUSSIAN to "РУС", TranslateLanguage.ENGLISH to "ENG", TranslateLanguage.JAPANESE to "日本語")
            val gap = dp(6f)
            val side = dp(12f)
            val cellW = (w - side * 2 - gap * 2) / 3f
            targets.forEachIndexed { i, pair ->
                val r = RectF(side + i * (cellW + gap), dp(91f), side + i * (cellW + gap) + cellW, dp(126f))
                p.color = if (translatorTarget == pair.first) Color.rgb(8, 77, 145) else Color.rgb(5, 25, 58)
                c.drawRoundRect(r, dp(8f), dp(8f), p)
                outline(c, r)
                drawText(c, pair.second, r.centerX(), r.centerY(), 13f,
                    if (translatorTarget == pair.first) Color.WHITE else silver)
            }
            val preview = if (selectedSourceText.isBlank()) "Сначала выдели фразу в поле ввода" else selectedSourceText
            drawText(c, preview.take(58), w * 0.5f, dp(151f), 9f, ink)
            drawText(c, translationStatus.take(64), w * 0.5f, dp(174f), 8f, silver)
            val translate = RectF(w * 0.12f, dp(191f), w * 0.48f, dp(229f))
            val insert = RectF(w * 0.52f, dp(191f), w * 0.88f, dp(229f))
            p.color = Color.rgb(5, 55, 112); c.drawRoundRect(translate, dp(8f), dp(8f), p); outline(c, translate)
            p.color = Color.rgb(5, 55, 112); c.drawRoundRect(insert, dp(8f), dp(8f), p); outline(c, insert)
            drawText(c, if (translating) "..." else "Перевести", translate.centerX(), translate.centerY(), 11f)
            drawText(c, "Вставить", insert.centerX(), insert.centerY(), 11f)
            if (translatedText.isNotBlank()) drawText(c, translatedText.take(70), w * 0.5f, dp(247f), 8f, Color.rgb(105, 218, 255))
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

        private fun handleReferenceTouch(event: MotionEvent): Boolean {
            val scale = currentScale()
            val artworkWidth = minOf(width.toFloat(), dp(280f) * scale * (1024f / 576f))
            val artworkLeft = (width.toFloat() - artworkWidth) / 2f
            val x = ((event.x - artworkLeft) / artworkWidth).coerceIn(0f, 1f)
            val y = (event.y / scale) / dp(280f)
            if (event.action == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y; return true }
            if (event.action == MotionEvent.ACTION_CANCEL) return true
            if (event.action != MotionEvent.ACTION_UP) return true
            val input = currentInputConnection ?: return true
            val startY = (downY / scale) / dp(280f)
            val dx = event.x - downX
            if (startY in 0.84f.. 0.99f && ((downX - artworkLeft) / artworkWidth) in 0.34f.. 0.69f && kotlin.math.abs(dx) > dp(28f)) {
                english = !english; shifted = false; invalidate(); return true
            }
            if (voiceDesign) {
                if (y < 0.17f) {
                    when {
                        x in 0.37f.. 0.51f -> pasteClipboard(input)
                        x in 0.52f.. 0.66f -> Toast.makeText(this@ManaImeService, "Автозамена пока не подключена", Toast.LENGTH_SHORT).show()
                        x in 0.67f.. 0.74f -> { panelMode = 1; invalidate() }
                        x in 0.75f.. 0.83f -> { panelMode = 2; invalidate() }
                        x in 0.83f.. 0.91f -> startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        x > 0.91f -> { voiceDesign = false; invalidate() }
                    }
                    return true
                }
                if (y in 0.18f.. 0.30f) { input.commitText((x * 10).toInt().coerceIn(0,9).let { if (it == 9) "0" else (it+1).toString() },1); return true }
                if (y in 0.31f.. 0.45f) { commitFromRow(input, x * width, if (english) rowsEn[0] else rowsRu[0],0); return true }
                if (y in 0.46f.. 0.61f) { commitFromRow(input, x * width, if (english) rowsEn[1] else rowsRu[1],1); return true }
                if (y in 0.62f.. 0.77f) {
                    val row=if(english) rowsEn[2] else rowsRu[2]
                    when { x<0.12f -> { shifted=!shifted; invalidate() }; x>0.88f -> input.deleteSurroundingText(1,0); else -> commitFromRow(input,((x-0.12f)/0.76f*width).coerceIn(0f,width.toFloat()),row,2) }
                    return true
                }
                if (y in 0.78f.. 0.96f) {
                    when {
                        x<0.12f -> { symbols=!symbols; invalidate() }
                        x in 0.12f.. 0.21f -> { english=!english; invalidate() }
                        x in 0.21f.. 0.30f -> { panelMode=1; invalidate() }
                        x in 0.31f.. 0.60f -> input.commitText(" ",1)
                        x in 0.60f.. 0.79f -> { english=x>0.69f; invalidate() }
                        x in 0.79f.. 0.89f -> startVoiceRecognition(english)
                        x>=0.89f -> { val a=(currentInputEditorInfo?.imeOptions?:0) and EditorInfo.IME_MASK_ACTION; if(a!=EditorInfo.IME_ACTION_NONE && a!=EditorInfo.IME_ACTION_UNSPECIFIED) input.performEditorAction(a) else input.commitText("\n",1) }
                    }
                    return true
                }
                return true
            }
            if (y in 0.20f.. 0.35f) {
                when {
                    x<0.08f -> pasteClipboard(input)
                    x in 0.20f.. 0.29f -> { voiceDesign=true; invalidate() }
                    x in 0.29f.. 0.38f -> { panelMode=2; invalidate() }
                    x in 0.38f.. 0.47f -> { panelMode=3; invalidate() }
                    x in 0.47f.. 0.56f -> { panelMode=1; invalidate() }
                    x in 0.86f.. 0.95f -> { english=!english; invalidate() }
                    x>=0.95f -> startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                return true
            }
            if (y in 0.34f.. 0.46f) { val i=(x*10).toInt().coerceIn(0,9); input.commitText(if(i==9) "0" else (i+1).toString(),1); return true }
            val rows=if(symbols) symbolRows() else if(english) rowsEn else rowsRu
            if (y in 0.47f.. 0.59f) { commitChar(input, rows[0][(x*rows[0].length).toInt().coerceIn(0,rows[0].lastIndex)]); return true }
            if (y in 0.60f.. 0.71f) { commitChar(input, rows[1][(x*rows[1].length).toInt().coerceIn(0,rows[1].lastIndex)]); return true }
            if (y in 0.72f.. 0.84f) {
                when {
                    x<0.12f -> { shifted=!shifted; invalidate() }
                    x>0.88f -> if(event.eventTime-event.downTime>430L) deletePreviousWord() else input.deleteSurroundingText(1,0)
                    else -> { val i=(((x-0.13f)/0.74f)*rows[2].length).toInt().coerceIn(0,rows[2].lastIndex); if(event.eventTime-event.downTime>430L && !english && !symbols && i==4) { input.commitText(if(shifted) "Ё" else "ё",1); shifted=false } else commitChar(input, rows[2][i]) }
                }
                return true
            }
            if (y in 0.84f.. 0.99f) {
                when {
                    x<0.13f -> { symbols=!symbols; symbolPage=0; invalidate() }
                    x in 0.13f.. 0.23f -> { panelMode=1; invalidate() }
                    x in 0.23f.. 0.34f -> { voiceDesign=true; invalidate() }
                    x in 0.34f.. 0.69f -> input.commitText(" ",1)
                    x in 0.69f.. 0.80f -> { english=!english; invalidate() }
                    x in 0.80f.. 0.90f -> { panelMode=3; invalidate() }
                    x>=0.90f -> { val a=(currentInputEditorInfo?.imeOptions?:0) and EditorInfo.IME_MASK_ACTION; if(a!=EditorInfo.IME_ACTION_NONE && a!=EditorInfo.IME_ACTION_UNSPECIFIED) input.performEditorAction(a) else input.commitText("\n",1) }
                }
            }
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (panelMode == 0 && !symbols) return handleReferenceTouch(event)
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
            if (startY in dp(219f)..dp(258f) &&
                downX in (w * 0.313f)..(w * 0.780f) &&
                kotlin.math.abs(x - downX) > dp(34f)) {
                english = !english
                shifted = false
                invalidate()
                return true
            }

            if (y <= dp(42f)) {
                when {
                    x in (w * 0.012f)..(w * 0.075f) -> pasteClipboard(input)
                    x in (w * 0.084f)..(w * 0.147f) -> (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                    x in (w * 0.156f)..(w * 0.219f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                    x in (w * 0.228f)..(w * 0.291f) -> {
                        if (panelMode != 3) {
                            val selected = input.getSelectedText(0)?.toString().orEmpty()
                            sourceWasSelected = selected.isNotBlank()
                            selectedSourceText = if (sourceWasSelected) selected
                                else input.getTextBeforeCursor(300, 0)?.toString().orEmpty().takeLast(300)
                            translatedText = ""
                            translationStatus = if (selectedSourceText.isBlank()) "Введи текст, затем нажми Переводчик" else "Выбери язык и нажми Перевести"
                        }
                        panelMode = if (panelMode == 3) 0 else 3
                        invalidate()
                    }
                    x in (w * 0.300f)..(w * 0.363f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                    x in (w * 0.372f)..(w * 0.435f) -> { english = !english; shifted = false; invalidate() }
                    x in (w * 0.925f)..(w * 0.988f) -> try {
                        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) { }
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
                    if (x < w * 0.5f) runTranslation()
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
            val rows = if (symbols) symbolRows() else if (english) rowsEn else rowsRu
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
                        x < leftControlEnd -> { shifted = !shifted; invalidate() }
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

        private fun commitChar(input: InputConnection, ch: Char) {
            input.commitText(if (shifted) ch.uppercaseChar().toString() else ch.toString(), 1)
            if (shifted) { shifted = false; invalidate() }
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
            when {
                x in (w * 0.010f)..(w * 0.130f) -> {
                    if (!symbols) { symbols = true; symbolPage = 0 }
                    else if (symbolPage < 2) symbolPage++
                    else { symbols = false; symbolPage = 0 }
                    invalidate()
                }
                x in (w * 0.140f)..(w * 0.216f) -> input.commitText(".", 1)
                x in (w * 0.229f)..(w * 0.303f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                x in (w * 0.313f)..(w * 0.780f) -> input.commitText(" ", 1)
                x in (w * 0.790f)..(w * 0.868f) -> startVoiceRecognition(english)
                x in (w * 0.880f)..(w * 0.992f) -> {
                    val opts = currentInputEditorInfo?.imeOptions ?: 0
                    val action = opts and EditorInfo.IME_MASK_ACTION
                    if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED)
                        input.performEditorAction(action)
                    else input.commitText("\n", 1)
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