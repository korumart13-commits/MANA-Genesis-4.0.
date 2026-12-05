package com.mana.voice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Loads the approved 16:13 portrait when it is supplied as an app asset.
 * Until then, use a neutral MANA navy backdrop rather than showing the
 * known-unapproved legacy portrait as if it were the user's chosen artwork.
 */
internal object ManaWallpaper {
    private const val APPROVED_ASSET = "mana_character_approved_2026-12-05_1613.webp"

    fun loadKeyboardReference(context: Context): Bitmap =
        loadReference(context, "mana_keyboard_reference.webp")

    fun loadVoiceReference(context: Context): Bitmap =
        loadReference(context, "mana_voice_reference.webp")

    private fun loadReference(context: Context, name: String): Bitmap {
        return context.assets.open(name).use { input ->
            BitmapFactory.decodeStream(input) ?: error("Cannot decode $name")
        }
    }

    fun load(context: Context): Bitmap {
        val approved = runCatching {
            context.assets.open(APPROVED_ASSET).use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
        return approved ?: createNeutralFallback()
    }

    private fun createNeutralFallback(): Bitmap {
        val width = 480
        val height = 900
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            Color.rgb(3, 8, 24), Color.rgb(5, 23, 53),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = RadialGradient(
            width * 0.52f, height * 0.48f, width * 0.62f,
            intArrayOf(Color.argb(48, 0, 115, 220), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        return bitmap
    }
}
