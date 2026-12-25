package app.scanova.feature.scan.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import app.scanova.core.data.model.MarkupStroke
import app.scanova.core.data.model.MarkupTool
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * Draws text and blackouts, the markup that is not a line. The live preview
 * and the final render both call this, so they cannot differ.
 */
internal object MarkupPainter {
    /** Distance between two lines of text, in units of the letter height. */
    private const val LINE_HEIGHT = 1.25f

    /** Text is measured at this size and scaled: hinting makes small sizes a little wider. */
    private const val MEASURE_SIZE = 200f

    fun handles(stroke: MarkupStroke): Boolean = stroke.tool == MarkupTool.BLACKOUT || stroke.tool == MarkupTool.TEXT

    /** Draws [stroke] on a page [width] x [height] pixels large. */
    fun draw(canvas: Canvas, stroke: MarkupStroke, width: Float, height: Float) {
        when (stroke.tool) {
            MarkupTool.BLACKOUT -> drawBlackout(canvas, stroke, width, height)
            MarkupTool.TEXT -> drawText(canvas, stroke, width, height)
            MarkupTool.PEN, MarkupTool.HIGHLIGHTER -> Unit
        }
    }

    /** Width and height of [text] in units of its letter height. */
    fun measure(text: String): Pair<Float, Float> {
        val paint = textPaint(MEASURE_SIZE)
        val lines = text.split("\n")
        return max(1f, lines.maxOf { paint.measureText(it) }) / MEASURE_SIZE to lines.size * LINE_HEIGHT
    }

    private fun drawBlackout(canvas: Canvas, stroke: MarkupStroke, width: Float, height: Float) {
        val from = stroke.points.firstOrNull() ?: return
        val to = stroke.points.last()
        // No soft edges: every pixel the rectangle touches is covered completely.
        val paint = Paint().apply {
            color = stroke.color.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRect(
            kotlin.math.floor(min(from.x, to.x) * width),
            kotlin.math.floor(min(from.y, to.y) * height),
            kotlin.math.ceil(max(from.x, to.x) * width),
            kotlin.math.ceil(max(from.y, to.y) * height),
            paint,
        )
    }

    private fun drawText(canvas: Canvas, stroke: MarkupStroke, width: Float, height: Float) {
        val text = stroke.text?.takeIf { it.isNotBlank() } ?: return
        val start = stroke.points.firstOrNull() ?: return
        val towards = stroke.points.last()
        val size = stroke.width * width
        if (size < 1f) return
        val paint = textPaint(size).apply { color = stroke.color.toInt() }
        val angle = atan2((towards.y - start.y) * height, (towards.x - start.x) * width)
        canvas.save()
        canvas.translate(start.x * width, start.y * height)
        canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat())
        val metrics = paint.fontMetrics
        // The letters sit in the middle of their line.
        val baseline = (LINE_HEIGHT * size - (metrics.descent - metrics.ascent)) / 2 - metrics.ascent
        text.split("\n").forEachIndexed { index, line -> canvas.drawText(line, 0f, baseline + index * LINE_HEIGHT * size, paint) }
        canvas.restore()
    }

    private fun textPaint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size
        typeface = Typeface.SANS_SERIF
    }
}
