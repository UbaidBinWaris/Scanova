package app.scanova.feature.scan.editor

import app.scanova.core.data.model.MarkupStroke
import app.scanova.core.data.model.MarkupTool
import app.scanova.core.data.model.PagePoint
import app.scanova.core.data.signature.Signature

/** What is being put on the page. */
internal sealed interface PlacedContent {
    /** Width / height. */
    val aspect: Float

    data class Signed(val signature: Signature) : PlacedContent {
        override val aspect: Float get() = signature.aspect
    }

    /** [text] is [unitWidth] x [unitHeight] letter heights large. */
    data class Written(val text: String, val unitWidth: Float, val unitHeight: Float) : PlacedContent {
        override val aspect: Float get() = unitWidth / unitHeight
    }
}

/**
 * A signature or text that can still be moved and resized. Its box is given in
 * fractions of the page: [left] and [width] of the page's width, [top] of its
 * height. It becomes ordinary markup with [toMarkup].
 *
 * Every function takes the page's aspect (width / height), because the box's
 * height in fractions of the page depends on it. Pure Kotlin, unit-tested.
 */
internal data class Placing(
    val content: PlacedContent,
    val color: Long,
    val left: Float,
    val top: Float,
    val width: Float,
) {
    fun height(pageAspect: Float): Float = width * pageAspect / content.aspect

    /** Moved by fractions of the page; it always stays on the page. */
    fun moved(dx: Float, dy: Float, pageAspect: Float): Placing = copy(left = left + dx, top = top + dy).inside(pageAspect)

    /** Grown or shrunk by [factor] around its middle, never larger than the page. */
    fun scaled(factor: Float, pageAspect: Float): Placing {
        val widest = minOf(1f, content.aspect / pageAspect)
        val next = (width * factor).coerceIn(minOf(MIN_WIDTH, widest), widest)
        val before = height(pageAspect)
        val grown = copy(width = next)
        return grown.copy(left = left - (next - width) / 2, top = top - (grown.height(pageAspect) - before) / 2).inside(pageAspect)
    }

    /** Other content in the same place, with letters as large as before. */
    fun withContent(next: PlacedContent, pageAspect: Float): Placing {
        val before = content
        val nextWidth = if (before is PlacedContent.Written && next is PlacedContent.Written) width / before.unitWidth * next.unitWidth else width
        return copy(content = next, width = nextWidth).scaled(1f, pageAspect)
    }

    fun toMarkup(pageAspect: Float): List<MarkupStroke> = when (content) {
        is PlacedContent.Signed -> {
            val height = height(pageAspect)
            content.signature.strokes.map { stroke ->
                MarkupStroke(
                    tool = MarkupTool.PEN,
                    color = color,
                    width = maxOf(MIN_INK_WIDTH, width * INK_SHARE),
                    points = stroke.map { PagePoint(left + it.x * width, top + it.y * height) },
                )
            }
        }
        is PlacedContent.Written -> listOf(
            MarkupStroke(
                tool = MarkupTool.TEXT,
                color = color,
                width = width / content.unitWidth,
                points = listOf(PagePoint(left, top), PagePoint(left + width, top)),
                text = content.text,
            ),
        )
    }

    private fun inside(pageAspect: Float): Placing = copy(
        left = left.coerceIn(0f, maxOf(0f, 1f - width)),
        top = top.coerceIn(0f, maxOf(0f, 1f - height(pageAspect))),
    )

    companion object {
        private const val MIN_WIDTH = 0.06f

        /** Pen width of a signature, as a share of the signature's width. */
        private const val INK_SHARE = 0.013f
        private const val MIN_INK_WIDTH = 0.0016f

        private const val SIGNATURE_WIDTH = 0.38f
        private const val SIGNATURE_MIDDLE = 0.72f

        /** Height of the letters of new text, as a share of the page's width: about 11 pt on A4. */
        private const val LETTER_HEIGHT = 0.03f
        private const val TEXT_MIDDLE = 0.4f

        /** [content] where it is usually wanted: a signature near the bottom, text above the middle. */
        fun start(content: PlacedContent, color: Long, pageAspect: Float): Placing {
            val signed = content is PlacedContent.Signed
            val width = if (content is PlacedContent.Written) LETTER_HEIGHT * content.unitWidth else SIGNATURE_WIDTH
            val placing = Placing(content, color, left = 0f, top = 0f, width = width).scaled(1f, pageAspect)
            val middle = if (signed) SIGNATURE_MIDDLE else TEXT_MIDDLE
            return placing
                .copy(left = (1f - placing.width) / 2, top = middle - placing.height(pageAspect) / 2)
                .inside(pageAspect)
        }
    }
}
