package app.scanova.core.data.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import app.scanova.core.data.pdf.PdfStamp
import kotlin.math.max

/** Draws a watermark's text with the phone's own fonts, which have every script. */
internal object WatermarkStamp {
    private const val TEXT_SIZE = 160f
    private const val MAX_WIDTH = 2_400f
    private const val PADDING = 8

    /** Strong enough to be seen on a photo, light enough to read the page through it. */
    private const val OPACITY = 0.24f

    fun of(text: String): PdfStamp? {
        val line = text.trim().replace(Regex("\\s+"), " ").take(PdfOptions.MAX_WATERMARK_LENGTH)
        if (line.isEmpty()) return null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = TEXT_SIZE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val natural = paint.measureText(line)
        if (natural > MAX_WIDTH) paint.textSize *= MAX_WIDTH / natural
        val bounds = Rect().also { paint.getTextBounds(line, 0, line.length, it) }
        val width = max(1, bounds.width()) + 2 * PADDING
        val height = max(1, bounds.height()) + 2 * PADDING
        val bitmap = createBitmap(width, height)
        try {
            Canvas(bitmap).drawText(line, PADDING - bounds.left.toFloat(), PADDING - bounds.top.toFloat(), paint)
            val pixels = IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
            return PdfStamp(width, height, ByteArray(pixels.size) { (Color.alpha(pixels[it]) * OPACITY).toInt().toByte() })
        } finally {
            bitmap.recycle()
        }
    }
}
