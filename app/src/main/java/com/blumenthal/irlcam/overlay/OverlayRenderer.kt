package com.blumenthal.irlcam.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.blumenthal.irlcam.Settings
import com.blumenthal.irlcam.chat.ChatMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zeichnet ALLE Overlays in ein einziges transparentes Bild (1280x720).
 * So kostet das im Videostrom nur einen Zeichenschritt.
 */
class OverlayRenderer(private val settings: Settings) {
    companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        private const val MARGIN = 24f
        // 0 oben links, 1 oben rechts, 2 unten rechts, 3 unten links
        val POSITIONS = arrayOf("oben links", "oben rechts", "unten rechts", "unten links")
    }

    private var logo: Bitmap? = null
    private var logoStamp = 0L

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 30f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 0, 0, 0) }

    fun hasContent(): Boolean =
        (settings.logoEnabled && settings.logoFile.exists()) ||
            (settings.textEnabled && settings.text.isNotBlank()) ||
            settings.clockEnabled || settings.chatOverlay

    /** Pausenbild: dunkel, Logo (falls vorhanden) und Text in der Mitte. Wird nur einmal pro Änderung gezeichnet. */
    fun renderBrb(text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(14, 14, 16))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = 72f
        }
        val room = WIDTH - 160f
        val measured = paint.measureText(text)
        if (measured > room) paint.textSize = 72f * room / measured
        var baseline = HEIGHT / 2f + paint.textSize / 3f
        loadLogo()?.let { image ->
            val height = minOf(240f, HEIGHT * 0.38f)
            val width = height * image.width / image.height
            val maxWidth = WIDTH * 0.5f
            val scale = if (width > maxWidth) maxWidth / width else 1f
            val w = width * scale
            val h = height * scale
            val top = HEIGHT / 2f - h - 24f
            canvas.drawBitmap(image, null, RectF((WIDTH - w) / 2, top, (WIDTH + w) / 2, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
            baseline = HEIGHT / 2f + paint.textSize
        }
        canvas.drawText(text, WIDTH / 2f, baseline, paint)
        return bitmap
    }

    fun render(chat: List<ChatMessage>, text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val used = FloatArray(4) // bereits belegte Höhe je Ecke

        if (settings.logoEnabled) loadLogo()?.let { image ->
            var width = WIDTH * settings.logoWidth / 100f
            var height = width * image.height / image.width
            val maxHeight = HEIGHT - 2 * MARGIN
            if (height > maxHeight) {
                width *= maxHeight / height
                height = maxHeight
            }
            val box = place(settings.logoPosition, width, height, used)
            canvas.drawBitmap(image, null, box, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        if (settings.clockEnabled) {
            val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date())
            drawLines(canvas, settings.clockPosition, listOf(Line("", time, Color.WHITE)), used)
        }
        if (settings.textEnabled && text.isNotBlank()) {
            val lines = text.lines().filter { it.isNotBlank() }.take(6).map { Line("", it, Color.WHITE) }
            drawLines(canvas, settings.textPosition, lines, used)
        }
        if (settings.chatOverlay && chat.isNotEmpty()) {
            val lines = chat.takeLast(6).map { Line(it.name + ": ", it.text, nameColor(it.color)) }
            drawLines(canvas, settings.chatPosition, lines, used)
        }
        return bitmap
    }

    private class Line(val name: String, val text: String, val color: Int)

    private fun drawLines(canvas: Canvas, position: Int, lines: List<Line>, used: FloatArray) {
        val maxWidth = 520f
        val lineHeight = 40f
        val padding = 12f
        val fitted = lines.map { line ->
            val nameWidth = textPaint.measureText(line.name)
            val available = (maxWidth - nameWidth).coerceAtLeast(60f)
            var text = line.text
            val count = textPaint.breakText(text, true, available, null)
            if (count < text.length) text = text.take((count - 1).coerceAtLeast(0)) + "…"
            Triple(line, text, nameWidth + textPaint.measureText(text))
        }
        val width = fitted.maxOf { it.third } + 2 * padding
        val height = lines.size * lineHeight + padding
        val box = place(position, width, height, used)
        canvas.drawRoundRect(box, 10f, 10f, background)
        var y = box.top + 36f
        for ((line, text, _) in fitted) {
            var x = box.left + padding
            if (line.name.isNotEmpty()) {
                textPaint.color = line.color
                canvas.drawText(line.name, x, y, textPaint)
                x += textPaint.measureText(line.name)
            }
            textPaint.color = Color.WHITE
            canvas.drawText(text, x, y, textPaint)
            y += lineHeight
        }
    }

    private fun place(position: Int, width: Float, height: Float, used: FloatArray): RectF {
        val corner = position.coerceIn(0, 3)
        val right = corner == 1 || corner == 2
        val bottom = corner == 2 || corner == 3
        val left = if (right) WIDTH - MARGIN - width else MARGIN
        val top = if (bottom) HEIGHT - MARGIN - used[corner] - height else MARGIN + used[corner]
        used[corner] += height + 10f
        return RectF(left, top, left + width, top + height)
    }

    private fun nameColor(value: String): Int =
        runCatching { Color.parseColor(value) }.getOrDefault(Color.rgb(169, 112, 255))

    private fun loadLogo(): Bitmap? {
        val file = settings.logoFile
        if (!file.exists()) return null
        if (logo == null || logoStamp != file.lastModified()) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > WIDTH * 2 || bounds.outHeight / sample > HEIGHT * 2) sample *= 2
            logo = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            logoStamp = file.lastModified()
        }
        return logo
    }
}
