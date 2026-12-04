package com.mana.voice

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import kotlin.math.max

/**
 * Mana Voice custom IME.
 * Compact, responsive monochrome graphite design based on the user's approved reference.
 */
class ManaImeService : InputMethodService() {
    private var keyboard: ManaKeyboardView? = null

    private fun desiredKeyboardHeightPx(): Int {
        val screenDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        val keyboardDp = (screenDp * 0.5f - 20f).coerceIn(320f, 390f)
        return (keyboardDp * resources.displayMetrics.density).toInt()
    }

    override fun onCreateInputView(): View {
        return ManaKeyboardView().also {
            keyboard = it
            it.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                desiredKeyboardHeightPx()
            )
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        keyboard?.invalidate()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboard?.invalidate()
    }

    inner class ManaKeyboardView : View(this@ManaImeService) {
        private val d = resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val wallpaper: Bitmap by lazy { ManaWallpaper.bitmap }
        private val navy = Color.rgb(9, 10, 13)
        private val deep = Color.rgb(20, 21, 25)
        private val electric = Color.rgb(205, 211, 220)
        private val cyan = Color.rgb(224, 228, 234)
        private val pale = Color.rgb(225, 242, 255)
        private val rowsRu = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        private val rowsEn = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private var english = false
        private var shifted = false
        private var symbols = false
        private var autoReplace = true
        private var lastTouchX = 0f
        private var lastTouchY = 0f

        private fun dp(v: Float) = v * d
        private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = pale) {
            p.style = Paint.Style.FILL
            p.shader = null
            p.color = color
            p.textAlign = Paint.Align.CENTER
            p.textSize = dp(size)
            p.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            c.drawText(value, x, y - (p.ascent() + p.descent()) / 2f, p)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            // Do not accept the IME window's full-screen EXACTLY height.
            setMeasuredDimension(w, dp(280f).toInt())
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val scaleY = height / dp(280f)
            c.save()
            c.scale(1f, scaleY)
            val w = width.toFloat()
            val h = dp(280f)
            c.drawColor(navy)

            p.shader = LinearGradient(0f, 0f, w, h, navy, deep, Shader.TileMode.CLAMP)
            p.style = Paint.Style.FILL
            c.drawRect(0f, 0f, w, h, p)
            p.shader = null

            drawBackdrop(c, w, h)
            drawHeader(c, w)
            drawNumberRow(c, w)
            val rowTop = dp(97f)
            val rowH = dp(39f)
            val gap = dp(5f)
            val rows = if (english) rowsEn else rowsRu
            drawLetterRow(c, w, rowTop, rowH, rows[0], 0)
            drawLetterRow(c, w, rowTop + rowH + gap, rowH, rows[1], 1)
            drawThirdRow(c, w, rowTop + (rowH + gap) * 2f, rowH, rows[2])
            drawBottomBar(c, w, h)
            c.restore()
        }

        private fun drawBackdrop(c: Canvas, w: Float, h: Float) {
            // The portrait is a subdued, darkened layer behind the glass keys.
            val artArea = Rect(0, dp(43f).toInt(), w.toInt(), (h - dp(53f)).toInt())
            p.alpha = 88
            c.drawBitmap(wallpaper, null, artArea, p)
            p.alpha = 255
            p.style = Paint.Style.FILL
            p.color = Color.argb(82, 8, 8, 10)
            c.drawRect(artArea, p)
            // Restrained dark infinity motif; no flat light-blue key backgrounds.
            val cx = w * .5f
            val cy = h * .55f
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(2f)
            p.color = Color.argb(18, 220, 225, 232)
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

        private fun drawHeader(c: Canvas, w: Float) {
            val height = dp(43f)
            p.style = Paint.Style.FILL
            p.color = Color.argb(235, 17, 18, 22)
            c.drawRoundRect(dp(5f), dp(3f), w - dp(5f), height, dp(10f), dp(10f), p)
            metallicOutline(c, RectF(dp(5f), dp(3f), w - dp(5f), height), dp(10f), 1f)

            drawInfinity(c, dp(28f), dp(22f), dp(16f))
            text(c, "MANA Voice", dp(115f), dp(18f), 16f, Color.WHITE)
            text(c, "AI  •  Infinity  •  Your Assistant", dp(125f), dp(33f), 7f, cyan)

            val compact = w < dp(390f)
            val rightStart = if (compact) w - dp(100f) else w - dp(210f)
            if (!compact) {
                drawHeaderPill(c, rightStart, dp(8f), dp(68f), dp(28f), "▤", "Буфер")
                drawHeaderPill(c, rightStart + dp(73f), dp(8f), dp(75f), dp(28f), "Aa", if (autoReplace) "Авто Вкл." else "Авто Выкл.")
                text(c, "☺", w - dp(47f), dp(22f), 20f)
                text(c, "⚙", w - dp(18f), dp(22f), 19f)
            } else {
                text(c, "▤", w - dp(76f), dp(22f), 17f)
                text(c, "⚙", w - dp(28f), dp(22f), 18f)
            }
        }

        private fun drawHeaderPill(c: Canvas, x: Float, y: Float, ww: Float, hh: Float, icon: String, label: String) {
            val r = RectF(x, y, x + ww, y + hh)
            p.style = Paint.Style.FILL
            p.color = Color.argb(150, 29, 30, 35)
            c.drawRoundRect(r, dp(8f), dp(8f), p)
            metallicOutline(c, r, dp(8f), .8f)
            text(c, icon, x + dp(13f), y + hh / 2, 12f)
            text(c, label, x + ww * .62f, y + hh / 2, 7f)
        }

        private fun drawInfinity(c: Canvas, cx: Float, cy: Float, size: Float) {
            val path = Path().apply {
                moveTo(cx - size, cy)
                cubicTo(cx - size, cy - size * .85f, cx - size * .25f, cy - size * .85f, cx, cy)
                cubicTo(cx + size * .25f, cy + size * .85f, cx + size, cy + size * .85f, cx + size, cy)
                cubicTo(cx + size, cy - size * .85f, cx + size * .25f, cy - size * .85f, cx, cy)
                cubicTo(cx - size * .25f, cy + size * .85f, cx - size, cy + size * .85f, cx - size, cy)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(2.5f)
            p.color = cyan
            p.setShadowLayer(dp(7f), 0f, 0f, electric)
            c.drawPath(path, p)
            p.clearShadowLayer()
            p.style = Paint.Style.FILL
            val bolt = Path().apply {
                moveTo(cx + dp(3f), cy - dp(16f))
                lineTo(cx - dp(5f), cy + dp(1f))
                lineTo(cx + dp(2f), cy + dp(1f))
                lineTo(cx - dp(2f), cy + dp(16f))
                lineTo(cx + dp(9f), cy - dp(4f))
                lineTo(cx + dp(3f), cy - dp(4f))
                close()
            }
            p.color = cyan
            c.drawPath(bolt, p)
        }

        private fun metallicOutline(c: Canvas, r: RectF, radius: Float, stroke: Float) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(stroke)
            p.color = Color.argb(150, 190, 198, 208)
            p.setShadowLayer(dp(5f), 0f, 0f, electric)
            c.drawRoundRect(r, radius, radius, p)
            p.clearShadowLayer()
            p.style = Paint.Style.FILL
        }

        private fun drawKey(c: Canvas, x: Float, y: Float, ww: Float, hh: Float, label: String, bright: Boolean = false) {
            val r = RectF(x, y, x + ww, y + hh)
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(x, y, x + ww, y + hh,
                if (bright) Color.argb(185, 56, 61, 70) else Color.argb(155, 20, 23, 29),
                Color.argb(125, 10, 11, 14), Shader.TileMode.CLAMP)
            c.drawRoundRect(r, dp(8f), dp(8f), p)
            p.shader = null
            // A fine inner highlight gives the glass key its dimensional edge.
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(1f)
            p.color = Color.argb(150, 205, 211, 220)
            c.drawRoundRect(RectF(x + dp(1f), y + dp(1f), x + ww - dp(1f), y + hh - dp(1f)), dp(7f), dp(7f), p)
            p.style = Paint.Style.FILL
            text(c, label, x + ww / 2f, y + hh / 2f, if (label.length > 3) 9f else 17f, if (bright) Color.WHITE else pale)
        }

        private fun drawNumberRow(c: Canvas, w: Float) {
            val labels = if (symbols) listOf("!", "@", "#", "$", "%", "&", "-", "+", "(", ")") else "1234567890".map { it.toString() }
            val gap = dp(4f)
            val side = dp(5f)
            val ww = (w - side * 2 - gap * 9) / 10f
            labels.forEachIndexed { i, label -> drawKey(c, side + i * (ww + gap), dp(50f), ww, dp(41f), label) }
        }

        private fun drawLetterRow(c: Canvas, w: Float, y: Float, h: Float, labels: String, row: Int) {
            val gap = dp(4f)
            val side = dp(if (row == 1) 7f else 5f)
            val ww = (w - side * 2 - gap * (labels.length - 1)) / labels.length
            labels.forEachIndexed { i, char ->
                val label = if (shifted) char.uppercaseChar().toString() else char.toString()
                drawKey(c, side + i * (ww + gap), y, ww, h, label)
            }
        }

        private fun drawThirdRow(c: Canvas, w: Float, y: Float, h: Float, labels: String) {
            val gap = dp(4f)
            val side = dp(5f)
            val count = labels.length + 2
            val ww = (w - side * 2 - gap * (count - 1)) / count
            drawKey(c, side, y, ww, h, "⇧", true)
            labels.forEachIndexed { i, char ->
                val label = if (shifted) char.uppercaseChar().toString() else char.toString()
                drawKey(c, side + (i + 1) * (ww + gap), y, ww, h, label)
            }
            drawKey(c, side + (count - 1) * (ww + gap), y, ww, h, "⌫", true)
        }

        private fun drawBottomBar(c: Canvas, w: Float, h: Float) {
            val y = h - dp(53f)
            val hh = dp(47f)
            val gap = dp(4f)
            val side = dp(5f)
            val weights = listOf(1.05f, .8f, .8f, 2.45f, 1.65f, .8f, 1.05f)
            val total = w - side * 2 - gap * 6
            val unit = total / weights.sum()
            val labels = listOf(if (symbols) "ABC" else "?123", "◎", "☺", "MANA Voice", if (english) "EN  RU  日本" else "RU  EN  日本", "♩", "↵")
            var x = side
            labels.forEachIndexed { i, label ->
                val ww = unit * weights[i]
                drawKey(c, x, y, ww, hh, label, i == 0 || i == 3 || i == 6)
                if (i == 3) {
                    drawInfinity(c, x + ww * .22f, y + hh * .5f, dp(10f))
                    text(c, "Dream. Create. Live.", x + ww * .65f, y + hh * .72f, 6f, cyan)
                }
                if (i == 4) {
                    val activeX = x + if (english) ww * .25f else ww * .08f
                    p.color = cyan
                    c.drawRoundRect(activeX, y + hh - dp(3f), activeX + ww * .16f, y + hh - dp(1f), dp(2f), dp(2f), p)
                }
                x += ww + gap
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP) return true
            val x = event.x
            val scaleY = height / dp(280f)
            val y = event.y / scaleY
            val w = width.toFloat()
            val input = currentInputConnection ?: return true

            if (y < dp(43f)) {
                if (x > w - dp(42f)) { /* Settings shortcut will be wired in the next UI pass. */ }
                else if (x > w - dp(90f)) insertEmoji(input)
                else if (x > dp(175f) && x < w - dp(95f)) autoReplace = !autoReplace
                else if (x < dp(155f) && x > dp(70f)) pasteClipboard(input)
                invalidate()
                return true
            }
            if (y in dp(50f)..dp(91f)) {
                val index = ((x / w) * 10).toInt().coerceIn(0, 9)
                val chars = if (symbols) "!@#$%&-+()" else "1234567890"
                input.commitText(chars[index].toString(), 1)
                return true
            }
            val top = dp(97f)
            val rowH = dp(39f)
            val gap = dp(5f)
            if (y >= top && y < top + rowH) {
                commitFromRow(input, x, if (english) rowsEn[0] else rowsRu[0], 0)
                return true
            }
            if (y >= top + rowH + gap && y < top + (rowH + gap) * 2) {
                commitFromRow(input, x, if (english) rowsEn[1] else rowsRu[1], 1)
                return true
            }
            if (y >= top + (rowH + gap) * 2 && y < top + (rowH + gap) * 3) {
                val labels = if (english) rowsEn[2] else rowsRu[2]
                val count = labels.length + 2
                val index = ((x / w) * count).toInt().coerceIn(0, count - 1)
                when (index) {
                    0 -> { shifted = !shifted; invalidate() }
                    count - 1 -> input.deleteSurroundingText(1, 0)
                    else -> commitChar(input, labels[index - 1])
                }
                return true
            }
            if (y >= height - dp(53f)) {
                val weights = listOf(1.05f, .8f, .8f, 2.45f, 1.65f, .8f, 1.05f)
                val unit = (w - dp(10f) - dp(24f)) / weights.sum()
                var cursor = dp(5f)
                val index = weights.indices.firstOrNull { i ->
                    val end = cursor + unit * weights[i]
                    val hit = x >= cursor && x <= end
                    cursor = end + dp(4f)
                    hit
                } ?: 6
                when (index) {
                    0 -> { symbols = !symbols; invalidate() }
                    1 -> { english = !english; invalidate() }
                    2 -> insertEmoji(input)
                    3 -> input.commitText(" ", 1)
                    4 -> { english = !english; invalidate() }
                    5 -> { /* Voice button: speech capture is not enabled in this build. */ }
                    6 -> {
                        val action = currentInputEditorInfo?.imeOptions ?: 0
                        val actionId = action and EditorInfo.IME_MASK_ACTION
                        if (actionId != EditorInfo.IME_ACTION_NONE && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                            input.performEditorAction(actionId)
                        } else input.commitText("\n", 1)
                    }
                }
                return true
            }
            return true
        }

        private fun commitFromRow(input: InputConnection, x: Float, chars: String, row: Int) {
            val side = dp(if (row == 1) 7f else 5f)
            val gap = dp(4f)
            val ww = (width - side * 2 - gap * (chars.length - 1)) / chars.length
            val index = ((x - side) / (ww + gap)).toInt().coerceIn(0, chars.lastIndex)
            commitChar(input, chars[index])
        }

        private fun commitChar(input: InputConnection, char: Char) {
            val value = if (shifted) char.uppercaseChar().toString() else char.toString()
            input.commitText(value, 1)
            if (shifted) { shifted = false; invalidate() }
        }

        private fun insertEmoji(input: InputConnection) = input.commitText("😊", 1)

        private fun pasteClipboard(input: InputConnection) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val item = clipboard.primaryClip?.getItemAt(0) ?: return
            val value = item.coerceToText(this@ManaImeService)
            if (value != null) input.commitText(value, 1)
        }
    }
}
