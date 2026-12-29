package com.knight.get

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream

object Covers {
    /** A plain cover with the artist's initials, for songs that come without a picture. */
    fun generated(artist: String): ByteArray {
        val size = 600
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val hue = ((Names.key(artist).hashCode() and 0x7fffffff) % 360).toFloat()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.45f)),
                Color.HSVToColor(floatArrayOf((hue + 40f) % 360f, 0.7f, 0.18f)),
                Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), fill)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 220f
            typeface = Typeface.DEFAULT_BOLD
        }
        val initials = artist.split(" ").filter { it.isNotEmpty() }.take(2)
            .joinToString("") { it.first().uppercase() }.ifEmpty { "K" }
        canvas.drawText(initials, size / 2f, size / 2f + 75f, text)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}
