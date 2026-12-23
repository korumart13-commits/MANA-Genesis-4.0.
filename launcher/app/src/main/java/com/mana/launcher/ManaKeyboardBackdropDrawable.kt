package com.mana.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** A faint MANA portrait watermark behind the translucent keyboard keys. */
class ManaKeyboardBackdropDrawable : Drawable() {
    private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(224, 7, 20, 38) }
    private val hair = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(35, 3, 8, 18) }
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 226, 231, 242) }
    private val outfit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(34, 9, 24, 44) }
    private val blue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(54, 84, 200, 245) }
    private val logo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(54, 84, 200, 245)
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val scale = minOf(b.width() / 360f, b.height() / 250f).coerceAtLeast(0.1f)
        val width = b.width() / scale
        val height = b.height() / scale
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(scale, scale)
        canvas.drawRoundRect(RectF(0f, 0f, width, height), 20f, 20f, base)

        val cx = width * 0.5f
        val cy = height * 0.34f
        // Long dark hair and side locks, matching MANA's established avatar silhouette.
        canvas.drawOval(cx - 65f, cy - 68f, cx + 65f, cy + 112f, hair)
        canvas.drawRoundRect(RectF(cx - 68f, cy - 8f, cx - 42f, height * 0.98f), 18f, 18f, hair)
        canvas.drawRoundRect(RectF(cx + 42f, cy - 8f, cx + 68f, height * 0.98f), 18f, 18f, hair)
        // Face, fringe, blue eyes and dark outfit.
        canvas.drawOval(cx - 45f, cy - 48f, cx + 45f, cy + 66f, face)
        val fringe = Path().apply {
            moveTo(cx - 46f, cy - 30f)
            cubicTo(cx - 22f, cy - 78f, cx + 8f, cy - 70f, cx + 45f, cy - 35f)
            cubicTo(cx + 18f, cy - 22f, cx + 2f, cy - 5f, cx - 16f, cy - 13f)
            cubicTo(cx - 30f, cy - 20f, cx - 37f, cy - 8f, cx - 46f, cy - 30f)
            close()
        }
        canvas.drawPath(fringe, hair)
        canvas.drawCircle(cx - 16f, cy + 10f, 4f, blue)
        canvas.drawCircle(cx + 16f, cy + 10f, 4f, blue)
        val shoulders = Path().apply {
            moveTo(cx - 46f, cy + 58f)
            cubicTo(cx - 112f, cy + 72f, cx - 138f, height * 0.76f, cx - 145f, height)
            lineTo(cx + 145f, height)
            cubicTo(cx + 138f, height * 0.76f, cx + 112f, cy + 72f, cx + 46f, cy + 58f)
            close()
        }
        canvas.drawPath(shoulders, outfit)

        // Signature lightning through the infinity mark on the chest.
        val infinity = Path().apply {
            moveTo(cx - 34f, height * 0.80f)
            cubicTo(cx - 60f, height * 0.72f, cx - 65f, height * 0.90f, cx - 34f, height * 0.84f)
            cubicTo(cx - 8f, height * 0.77f, cx + 8f, height * 0.77f, cx + 34f, height * 0.84f)
            cubicTo(cx + 65f, height * 0.90f, cx + 60f, height * 0.72f, cx + 34f, height * 0.80f)
            cubicTo(cx + 8f, height * 0.87f, cx - 8f, height * 0.87f, cx - 34f, height * 0.80f)
        }
        canvas.drawPath(infinity, logo)
        val lightning = Path().apply {
            moveTo(cx + 8f, height * 0.74f)
            lineTo(cx - 8f, height * 0.83f)
            lineTo(cx + 2f, height * 0.83f)
            lineTo(cx - 7f, height * 0.91f)
        }
        canvas.drawPath(lightning, logo)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { base.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { base.colorFilter = colorFilter }
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
