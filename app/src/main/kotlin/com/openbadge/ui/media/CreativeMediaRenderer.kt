package com.openbadge.ui.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

enum class PatternStyle { Checkerboard, Concentric, Diagonal }

/** Rasterizes offline creative sources at the selected badge's native dimensions. */
@Singleton
class CreativeMediaRenderer @Inject constructor() {
    fun text(value: String, width: Int, height: Int): Bitmap {
        require(value.isNotBlank()) { "Enter some text first" }
        require(value.length <= MAX_TEXT_LENGTH) { "Text is limited to $MAX_TEXT_LENGTH characters" }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val margin = (width * 0.08f).toInt()
        var textSize = height * 0.28f
        var layout: StaticLayout
        do {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                this.textSize = textSize
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            }
            layout = StaticLayout.Builder.obtain(value.trim(), 0, value.trim().length, paint, width - margin * 2)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            if (layout.height <= height - margin * 2) break
            textSize *= 0.88f
        } while (textSize > height * 0.08f)
        canvas.save()
        canvas.translate(0f, ((height - layout.height) / 2f).coerceAtLeast(margin.toFloat()))
        layout.draw(canvas)
        canvas.restore()
        return bitmap
    }

    fun qr(value: String, width: Int, height: Int): Bitmap {
        require(value.isNotBlank()) { "Enter text or a link to encode" }
        require(value.length <= MAX_QR_LENGTH) { "QR content is limited to $MAX_QR_LENGTH characters" }
        val matrix = QRCodeWriter().encode(
            value.trim(),
            BarcodeFormat.QR_CODE,
            width,
            height,
            mapOf(
                EncodeHintType.MARGIN to 2,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            ),
        )
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            val pixels = IntArray(width * height) { index ->
                if (matrix[index % width, index / width]) Color.BLACK else Color.WHITE
            }
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    fun pattern(style: PatternStyle, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        when (style) {
            PatternStyle.Checkerboard -> {
                val cell = (minOf(width, height) / 10f).coerceAtLeast(4f)
                var row = 0
                var y = 0f
                while (y < height) {
                    var col = 0
                    var x = 0f
                    while (x < width) {
                        if ((row + col) % 2 == 0) canvas.drawRect(x, y, x + cell, y + cell, paint)
                        x += cell
                        col++
                    }
                    y += cell
                    row++
                }
            }
            PatternStyle.Concentric -> {
                val step = (minOf(width, height) / 10f).coerceAtLeast(4f)
                var inset = 0f
                var filled = true
                while (inset < minOf(width, height) / 2f) {
                    if (filled) canvas.drawRect(inset, inset, width - inset, height - inset, paint)
                    inset += step
                    filled = !filled
                }
            }
            PatternStyle.Diagonal -> {
                val step = (minOf(width, height) / 8f).coerceAtLeast(4f)
                paint.strokeWidth = (step * 0.45f).coerceAtLeast(2f)
                var offset = -height.toFloat()
                while (offset < width) {
                    canvas.drawLine(offset, 0f, offset + height, height.toFloat(), paint)
                    offset += step
                }
            }
        }
        return bitmap
    }

    fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use { stream ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not encode generated content" }
        stream.toByteArray()
    }

    private companion object {
        const val MAX_TEXT_LENGTH = 120
        const val MAX_QR_LENGTH = 512
    }
}
