package com.mana.voice

import android.content.ClipData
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
        val screenDp = dm.heightPixels / dm.density
        // Keep the keyboard clear of the gesture/navigation area; shorten it slightly.
        val targetDp = (screenDp * 0.5f - 48f).coerceIn(270f, 360f)
        return (targetDp * dm.density).toInt()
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
        private val wallpaper: Bitmap by lazy { ManaWallpaper.bitmap }
        private val bg = Color.rgb(3, 8, 24)
        private val panel = Color.rgb(5, 23, 53)
        private val silver = Color.rgb(117, 190, 255)
        private val ink = Color.rgb(241, 248, 255)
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
        private var panelMode = 0 // 0 keyboard, 1 emoji, 2 sticker pack, 3 translator
        private var translatorTarget = TranslateLanguage.JAPANESE
        private var selectedSourceText = ""
        private var sourceWasSelected = false
        private var translatedText = ""
        private var translationStatus = "Выдели текст в сообщении и нажми Перевести"
        private var translating = false
        private var stickerPack = 0
        private var lastTouchX = 0f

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

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                desiredKeyboardHeightPx()
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scale = height / dp(280f)
            canvas.save()
            canvas.scale(1f, scale)
            val w = width.toFloat()
            val h = dp(280f)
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
            canvas.restore()
        }

        private fun drawBackdrop(c: Canvas, w: Float, h: Float) {
            val area = Rect(0, dp(42f).toInt(), w.toInt(), h.toInt())
            // Keep the character artwork as a subtle background, but make the
            // keyboard surface itself unmistakably deep navy (never pale/white).
            // Strongly suppress the light artwork underneath the keycaps.
            // The supplied reference has a dark navy keyboard, not a pale translucent one.
            p.alpha = 18
            c.drawBitmap(wallpaper, null, area, p)
            p.alpha = 255
            p.shader = LinearGradient(0f, area.top.toFloat(), 0f, area.bottom.toFloat(),
                Color.argb(246, 1, 8, 25), Color.argb(250, 1, 6, 20), Shader.TileMode.CLAMP)
            c.drawRect(area, p)
            p.shader = null
            val cx = w * .5f
            val cy = dp(155f)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(2f)
            p.color = Color.argb(34, 0, 142, 255)
            val path = Path().apply {
                moveTo(cx - dp(100f), cy)
                cubicTo(cx - dp(100f), cy - dp(45f), cx - dp(25f), cy - dp(45f), cx, cy)
                cubicTo(cx + dp(25f), cy + dp(45f), cx + dp(100f), cy + dp(45f), cx + dp(100f), cy)
                cubicTo(cx + dp(100f), cy - dp(45f), cx + dp(25f), cy - dp(45f), cx, cy)
                cubicTo(cx - dp(25f), cy + dp(45f), cx - dp(100f), cy + dp(45f), cx - dp(100f), cy)
            }
            c.drawPath(path, p)
            p.style = Paint.Style.FILL
        }

        private fun drawToolbar(c: Canvas, w: Float) {
            // Reference-matched MANA header: identity on the left, quick tools on the right.
            val header = RectF(dp(3f), dp(3f), w - dp(3f), dp(40f))
            p.shader = LinearGradient(0f, header.top, 0f, header.bottom,
                Color.argb(238, 5, 24, 61), Color.argb(218, 2, 9, 28), Shader.TileMode.CLAMP)
            c.drawRoundRect(header, dp(10f), dp(10f), p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.3f)
            p.color = Color.argb(220, 0, 133, 255)
            c.drawRoundRect(header, dp(10f), dp(10f), p)
            p.style = Paint.Style.FILL
            drawText(c, "∞⚡", w * .075f, dp(20f), 25f, neon)
            drawText(c, "MANA Voice", w * .245f, dp(15f), 16f, ink)
            drawText(c, "AI  •  Infinity  •  Your Assistant", w * .245f, dp(29f), 6.8f, silver)
            val labels = listOf("▤", if (english) "EN" else "RU", "☺", "♧", "⚙")
            val starts = listOf(.36f, .45f, .54f, .63f, .72f)
            labels.forEachIndexed { i, label ->
                val r = RectF(w * starts[i], dp(7f), w * (starts[i] + .08f), dp(35f))
                val selected = (i == 2 && panelMode == 1) || (i == 3 && panelMode == 2)
                p.shader = LinearGradient(r.left, r.top, r.right, r.bottom,
                    if (selected) Color.rgb(10, 65, 126) else Color.rgb(7, 30, 67),
                    Color.rgb(2, 10, 29), Shader.TileMode.CLAMP)
                c.drawRoundRect(r, dp(7f), dp(7f), p)
                p.shader = null
                p.style = Paint.Style.STROKE
                p.strokeWidth = dp(1f)
                p.color = if (selected) Color.rgb(0, 190, 255) else Color.rgb(28, 122, 220)
                c.drawRoundRect(r, dp(7f), dp(7f), p)
                p.style = Paint.Style.FILL
                drawText(c, label, r.centerX(), r.centerY(), if (i == 1) 13f else 17f,
                    if (selected) Color.WHITE else Color.rgb(195, 226, 255))
            }
            // Translator shortcut sits immediately to the right of Settings.
            val translateButton = RectF(w * .81f, dp(7f), w * .895f, dp(35f))
            p.shader = LinearGradient(translateButton.left, translateButton.top, translateButton.right, translateButton.bottom,
                Color.rgb(7, 42, 91), Color.rgb(2, 10, 29), Shader.TileMode.CLAMP)
            c.drawRoundRect(translateButton, dp(7f), dp(7f), p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1f)
            p.color = if (panelMode == 3) Color.rgb(0, 210, 255) else Color.rgb(28, 122, 220)
            c.drawRoundRect(translateButton, dp(7f), dp(7f), p)
            p.style = Paint.Style.FILL
            drawText(c, "文A", translateButton.centerX(), translateButton.centerY(), 13f, Color.rgb(195, 226, 255))
            // Small circular MANA portrait at the right edge, as in the supplied reference.
            val avatar = RectF(w * .91f, dp(5f), w * .99f, dp(38f))
            val avatarClip = Path().apply {
                addCircle(avatar.centerX(), avatar.centerY(), dp(15f), Path.Direction.CW)
            }
            c.save()
            c.clipPath(avatarClip)
            p.alpha = 255
            c.drawBitmap(wallpaper, null, avatar, p)
            c.restore()
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1.5f)
            p.color = neon
            c.drawCircle(avatar.centerX(), avatar.centerY(), dp(15f), p)
            p.style = Paint.Style.FILL
            p.color = neon
            c.drawRect(dp(5f), dp(40f), w - dp(5f), dp(41f), p)
        }

        private fun outline(c: Canvas, r: RectF) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(3f)
            p.color = Color.argb(62, 0, 164, 255)
            c.drawRoundRect(r, dp(8f), dp(8f), p)
            p.strokeWidth = dp(1.25f)
            p.color = Color.argb(245, 44, 166, 255)
            c.drawRoundRect(r, dp(8f), dp(8f), p)
            p.strokeWidth = dp(.55f)
            p.color = Color.argb(190, 190, 231, 255)
            val inner = RectF(r.left + dp(2f), r.top + dp(2f), r.right - dp(2f), r.bottom - dp(2f))
            c.drawRoundRect(inner, dp(6f), dp(6f), p)
            p.style = Paint.Style.FILL
        }

        private fun key(c: Canvas, x: Float, y: Float, ww: Float, hh: Float,
                        label: String, active: Boolean = false, size: Float = 17f) {
            val r = RectF(x, y, x + ww, y + hh)
            p.shader = LinearGradient(x, y, x + ww, y + hh,
                if (active) Color.rgb(9, 69, 130) else Color.rgb(8, 29, 62),
                Color.rgb(1, 7, 21), Shader.TileMode.CLAMP)
            c.drawRoundRect(r, dp(8f), dp(8f), p)
            p.shader = null
            p.color = Color.argb(48, 90, 190, 255)
            c.drawRoundRect(RectF(r.left + dp(2f), r.top + dp(2f), r.right - dp(2f), r.top + dp(5f)),
                dp(3f), dp(3f), p)
            outline(c, r)
            drawText(c, label, r.centerX(), r.centerY(), size,
                if (active) Color.rgb(89, 205, 255) else ink)
        }

        private fun drawKeys(c: Canvas, w: Float, h: Float) {
            val labels = if (symbols) listOf("!","@","#","$","%","&","-","+","(",")")
                         else "1234567890".map { it.toString() }
            val gap = dp(4f)
            val side = dp(5f)
            val kw = (w - side * 2 - gap * 9) / 10f
            labels.forEachIndexed { i, s -> key(c, side + i * (kw + gap), dp(46f), kw, dp(35f), s) }

            // Letter rows are raised: no tall branded header above them.
            val rows = if (english) rowsEn else rowsRu
            drawLetterRow(c, w, dp(88f), dp(39f), rows[0], 0)
            drawLetterRow(c, w, dp(131f), dp(39f), rows[1], 1)
            drawThirdRow(c, w, dp(174f), dp(39f), rows[2])
            drawBottomBar(c, w, h)
        }

        private fun drawLetterRow(c: Canvas, w: Float, y: Float, hh: Float,
                                  chars: String, row: Int) {
            val gap = dp(4f)
            val side = dp(if (row == 1) 7f else 5f)
            val kw = (w - side * 2 - gap * (chars.length - 1)) / chars.length
            chars.forEachIndexed { i, ch ->
                key(c, side + i * (kw + gap), y, kw, hh,
                    if (shifted) ch.uppercaseChar().toString() else ch.toString())
            }
        }

        private fun drawThirdRow(c: Canvas, w: Float, y: Float, hh: Float, chars: String) {
            val gap = dp(4f)
            val side = dp(5f)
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
            // Lift the bottom action row so it remains fully visible above system navigation.
            val y = h - dp(57f)
            val hh = dp(40f)
            val gap = dp(4f)
            val side = dp(5f)
            val weights = listOf(.95f, .95f, .65f, 2.7f, 1.0f, .85f)
            val total = w - side * 2 - gap * (weights.size - 1)
            val unit = total / weights.sum()
            val labels = listOf(if (symbols) "ABC" else "?123", if (english) "EN" else "RU", ",", "Пробел", "🎙", "↵")
            var x = side
            labels.forEachIndexed { i, label ->
                val ww = unit * weights[i]
                key(c, x, y, ww, hh, label, i == 0 || i == 5,
                    if (i == 3) 8.2f else 15f)
                x += ww + gap
            }
        }

        private fun drawEmojiPanel(c: Canvas, w: Float) {
            drawText(c, "ЭМОДЗИ", w * .5f, dp(52f), 10f, silver)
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
            drawText(c, "СТИКЕРЫ MANA", w * .5f, dp(51f), 10f, silver)
            drawText(c, if (files.isEmpty()) "Нет добавленных изображений" else
                files.size.toString() + " стикеров • " + (stickerPage + 1) + "/" + pageCount, w * .5f, dp(68f), 8f, silver)
            if (files.isEmpty()) {
                drawText(c, "Открой приложение Mana Voice", w * .5f, dp(130f), 11f, ink)
                drawText(c, "и добавь ZIP-пак с PNG / JPG / WebP", w * .5f, dp(151f), 9f, silver)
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
            drawText(c, "Проведи влево или вправо для других страниц", w * .5f, dp(254f), 8f, silver)
        }

        private fun drawTranslatorPanel(c: Canvas, w: Float) {
            drawText(c, "MANA TRANSLATOR", w * .5f, dp(58f), 12f, Color.rgb(90, 205, 255))
            drawText(c, "Перевод между русским, английским и японским", w * .5f, dp(78f), 8f, silver)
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
            drawText(c, preview.take(58), w * .5f, dp(151f), 9f, ink)
            drawText(c, translationStatus.take(64), w * .5f, dp(174f), 8f, silver)
            val translate = RectF(w * .12f, dp(191f), w * .48f, dp(229f))
            val insert = RectF(w * .52f, dp(191f), w * .88f, dp(229f))
            p.color = Color.rgb(5, 55, 112); c.drawRoundRect(translate, dp(8f), dp(8f), p); outline(c, translate)
            p.color = Color.rgb(5, 55, 112); c.drawRoundRect(insert, dp(8f), dp(8f), p); outline(c, insert)
            drawText(c, if (translating) "..." else "Перевести", translate.centerX(), translate.centerY(), 11f)
            drawText(c, "Вставить", insert.centerX(), insert.centerY(), 11f)
            if (translatedText.isNotBlank()) drawText(c, translatedText.take(70), w * .5f, dp(247f), 8f, Color.rgb(105, 218, 255))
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
            if (panelMode == 2 && event.action == MotionEvent.ACTION_DOWN) {
                stickerTouchStartX = event.x
                stickerTouchStartY = event.y / (height / dp(280f))
                return true
            }
            if (panelMode == 2 && event.action == MotionEvent.ACTION_UP) {
                val dx = event.x - stickerTouchStartX
                val dy = event.y / (height / dp(280f)) - stickerTouchStartY
                if (kotlin.math.abs(dx) > dp(35f) && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                    val pages = maxOf(1, (stickerFiles().size + 11) / 12)
                    stickerPage = (stickerPage + if (dx < 0) 1 else -1).coerceIn(0, pages - 1)
                    invalidate()
                    return true
                }
            }
            if (event.action != MotionEvent.ACTION_UP) return true
            val x = event.x
            val y = event.y / (height / dp(280f))
            val w = width.toFloat()
            val input = currentInputConnection ?: return true

            if (y <= dp(42f)) {
                when {
                    x in (w * .35f)..(w * .445f) -> pasteClipboard(input)
                    x in (w * .445f)..(w * .535f) -> { english = !english; invalidate() }
                    x in (w * .535f)..(w * .625f) -> { panelMode = if (panelMode == 1) 0 else 1; invalidate() }
                    x in (w * .625f)..(w * .715f) -> { panelMode = if (panelMode == 2) 0 else 2; invalidate() }
                    x in (w * .715f)..(w * .805f) -> try {
                        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) { }
                    x in (w * .805f)..(w * .90f) -> {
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
                if (y < dp(89f)) {
                    stickerPack = floor(x / (w / 3f)).toInt().coerceIn(0, 2)
                    invalidate()
                } else if (y >= dp(78f) && y < dp(244f)) {
                    val col = floor(x / (w / 4f)).toInt().coerceIn(0, 3)
                    val row = floor((y - dp(79f)) / dp(55f)).toInt().coerceIn(0, 2)
                    val index = stickerPage * 12 + row * 4 + col
                    val files = stickerFiles()
                    if (index in files.indices) sendSticker(input, files[index])
                }
                return true
            }

            if (y in dp(46f)..dp(81f)) {
                val index = floor(x / (w / 10f)).toInt().coerceIn(0, 9)
                val chars = if (symbols) "!@#$%&-+()" else "1234567890"
                input.commitText(chars[index].toString(), 1)
                return true
            }
            val rows = if (english) rowsEn else rowsRu
            when {
                y in dp(88f)..dp(127f) -> commitFromRow(input, x, rows[0], 0)
                y in dp(131f)..dp(170f) -> commitFromRow(input, x, rows[1], 1)
                y in dp(174f)..dp(213f) -> {
                    val side = dp(5f)
                    val gap = dp(4f)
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
                y >= dp(223f) -> handleBottomBar(input, x, w)
            }
            return true
        }

        private fun commitFromRow(input: InputConnection, x: Float, chars: String, row: Int) {
            val side = dp(if (row == 1) 7f else 5f)
            val gap = dp(4f)
            val kw = (width - side * 2 - gap * (chars.length - 1)) / chars.length
            val index = floor((x - side) / (kw + gap)).toInt().coerceIn(0, chars.lastIndex)
            commitChar(input, chars[index])
        }

        private fun commitChar(input: InputConnection, ch: Char) {
            input.commitText(if (shifted) ch.uppercaseChar().toString() else ch.toString(), 1)
            if (shifted) { shifted = false; invalidate() }
        }

        private fun handleBottomBar(input: InputConnection, x: Float, w: Float) {
            val weights = listOf(.95f, .95f, .65f, 2.7f, 1.0f, .85f)
            val gap = dp(4f)
            val side = dp(5f)
            val unit = (w - side * 2 - gap * 5) / weights.sum()
            var cursor = side
            val index = weights.indices.firstOrNull { i ->
                val end = cursor + unit * weights[i]
                val hit = x >= cursor && x <= end
                cursor = end + gap
                hit
            } ?: return
            when (index) {
                0 -> { symbols = !symbols; invalidate() }
                1 -> { english = !english; invalidate() }
                2 -> input.commitText(",", 1)
                3 -> input.commitText(" ", 1)
                4 -> startVoiceRecognition(english)
                5 -> {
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