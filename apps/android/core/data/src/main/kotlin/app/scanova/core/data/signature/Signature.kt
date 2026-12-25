package app.scanova.core.data.signature

import app.scanova.core.data.model.PagePoint
import kotlin.math.roundToInt

/**
 * A handwritten signature: its pen strokes, trimmed to their own box. Points
 * are fractions (0..1) of that box; [aspect] is the box's width / height.
 */
data class Signature(val strokes: List<List<PagePoint>>, val aspect: Float) {

    /** "aspect;x,y x,y;x,y …" with coordinates in ten-thousandths: a signature is a few kilobytes. */
    fun encode(): String = (listOf(aspect.toString()) + strokes.map { stroke -> stroke.joinToString(" ") { "${it.x.stored()},${it.y.stored()}" } })
        .joinToString(";")

    private fun Float.stored(): Int = (this * SCALE).roundToInt()

    companion object {
        private const val SCALE = 10_000f

        /** A box is never thinner than this share of its longer side: a straight line is a signature too. */
        private const val MIN_SIDE = 0.05f

        /** Null for nothing stored or something unreadable. */
        fun decodeOrNull(text: String?): Signature? {
            if (text.isNullOrBlank()) return null
            return runCatching {
                val parts = text.split(";")
                val strokes = parts.drop(1).map { stroke ->
                    stroke.split(" ").map { point ->
                        val (x, y) = point.split(",")
                        PagePoint((x.toInt() / SCALE).coerceIn(0f, 1f), (y.toInt() / SCALE).coerceIn(0f, 1f))
                    }
                }
                Signature(strokes, parts[0].toFloat()).takeIf { strokes.isNotEmpty() && it.aspect.isFinite() && it.aspect > 0f }
            }.getOrNull()
        }

        /** A signature from strokes in any unit (pixels of the pad); null when nothing was drawn. */
        fun fromStrokes(strokes: List<List<PagePoint>>): Signature? {
            val drawn = strokes.filter { it.isNotEmpty() }
            val points = drawn.flatten()
            // A tap is not a signature.
            if (points.size < 2) return null
            val left = points.minOf { it.x }
            val top = points.minOf { it.y }
            val fullWidth = points.maxOf { it.x } - left
            val fullHeight = points.maxOf { it.y } - top
            val longer = maxOf(fullWidth, fullHeight)
            if (longer <= 0f) return null
            val width = maxOf(fullWidth, longer * MIN_SIDE)
            val height = maxOf(fullHeight, longer * MIN_SIDE)
            // A line thinner than its box lies in the middle of it.
            val dx = (width - fullWidth) / 2
            val dy = (height - fullHeight) / 2
            return Signature(
                strokes = drawn.map { stroke -> stroke.map { PagePoint((it.x - left + dx) / width, (it.y - top + dy) / height) } },
                aspect = width / height,
            )
        }
    }
}
