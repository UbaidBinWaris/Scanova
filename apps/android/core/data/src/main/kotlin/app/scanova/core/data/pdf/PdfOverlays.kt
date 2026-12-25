package app.scanova.core.data.pdf

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The drawing instructions for what lies over a page's image. Lengths are in PDF points, from the bottom left. */
internal object PdfOverlays {
    /** Width of every Courier letter, in units of the font size. */
    private const val COURIER_WIDTH = 0.6

    /** How far letters like "g" reach below the line, in units of the font size. */
    private const val DESCENT = 0.21

    /** Space kept between two words, in units of the font size. */
    private const val MIN_WORD_GAP = 0.2

    /** A word is never squeezed below this share of its own width. */
    private const val MIN_WORD_SHARE = 0.5

    private const val LABEL_SIZE = 9.0
    private const val LABEL_BOTTOM = 14.0
    private const val LABEL_PADDING = 4.0

    /** Helvetica: a digit is 0.556 of the font size wide, a space or slash 0.278. */
    private const val DIGIT_WIDTH = 0.556
    private const val NARROW_WIDTH = 0.278

    private const val WATERMARK_SHARE_OF_DIAGONAL = 0.72
    private const val WATERMARK_MAX_HEIGHT_SHARE = 0.18

    fun number(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

    /** [words] at their places, in rendering mode 3: neither filled nor outlined, but there. */
    fun invisibleText(words: List<PdfWord>, pageWidth: Double, pageHeight: Double): String {
        // q … Q: the text settings would otherwise stay on and hide the page number too.
        val text = StringBuilder("q BT 3 Tr\n")
        words.forEachIndexed { index, word ->
            val encoded = winAnsi(word.text.trim())
            val size = word.height * pageHeight
            val width = min(word.width * pageWidth, roomBefore(words.getOrNull(index + 1), word, pageWidth, size))
            if (encoded.isEmpty() || width < 0.5 || size < 0.5) return@forEachIndexed
            val stretch = 100 * width / (encoded.size * COURIER_WIDTH * size)
            val baseline = pageHeight - (word.top + word.height) * pageHeight + DESCENT * size
            // The space after each word keeps words apart when the text is copied.
            text.append("/Text ${number(size)} Tf ${number(stretch)} Tz 1 0 0 1 ${number(word.left * pageWidth)} ${number(baseline)} Tm ")
                .append((encoded + ' '.code.toByte()).toPdfHex())
                .append(" Tj\n")
        }
        return text.append("ET Q\n").toString()
    }

    /**
     * How wide [word] may be so that a gap stays before [next] on the same line.
     * Recognised boxes sometimes touch, and readers then join the two words.
     */
    private fun roomBefore(next: PdfWord?, word: PdfWord, pageWidth: Double, size: Double): Double {
        val follows = next != null && next.left > word.left && next.top < word.top + word.height && word.top < next.top + next.height
        if (!follows) return Double.MAX_VALUE
        return ((next.left - word.left) * pageWidth - MIN_WORD_GAP * size).coerceAtLeast(MIN_WORD_SHARE * word.width * pageWidth)
    }

    /** "2 / 5" at the bottom, on a veil of white so it can be read on a dark page too. */
    fun pageNumber(label: String, pageWidth: Double): String {
        val width = LABEL_SIZE * label.sumOf { if (it.isDigit()) DIGIT_WIDTH else NARROW_WIDTH }
        val left = (pageWidth - width) / 2
        return "q /Veil gs 1 g ${number(left - LABEL_PADDING)} ${number(LABEL_BOTTOM - LABEL_PADDING)} " +
            "${number(width + 2 * LABEL_PADDING)} ${number(LABEL_SIZE + LABEL_PADDING)} re f Q\n" +
            "q 0.25 g BT /Label ${number(LABEL_SIZE)} Tf ${number(left)} ${number(LABEL_BOTTOM)} Td " +
            "${label.toByteArray(Charsets.US_ASCII).toPdfHex()} Tj ET Q\n"
    }

    /** [stamp] through the middle of the page, along its diagonal. */
    fun watermark(stamp: PdfStamp, pageWidth: Double, pageHeight: Double): String {
        val angle = atan2(pageHeight, pageWidth)
        val diagonal = hypot(pageWidth, pageHeight)
        val scale = min(WATERMARK_SHARE_OF_DIAGONAL * diagonal / stamp.width, WATERMARK_MAX_HEIGHT_SHARE * diagonal / stamp.height)
        val width = stamp.width * scale
        val height = stamp.height * scale
        val x = pageWidth / 2 - (width * cos(angle) - height * sin(angle)) / 2
        val y = pageHeight / 2 - (width * sin(angle) + height * cos(angle)) / 2
        return "q ${number(width * cos(angle))} ${number(width * sin(angle))} ${number(-height * sin(angle))} ${number(height * cos(angle))} " +
            "${number(x)} ${number(y)} cm /Mark Do Q\n"
    }

    /** [text] in the PDF fonts' own encoding; letters it does not have (documents are English) are left out. */
    private fun winAnsi(text: String): ByteArray {
        val encoder = Charset.forName("windows-1252").newEncoder()
            .onUnmappableCharacter(CodingErrorAction.IGNORE)
            .onMalformedInput(CodingErrorAction.IGNORE)
        val encoded: ByteBuffer = encoder.encode(CharBuffer.wrap(text))
        return ByteArray(encoded.remaining()).also(encoded::get)
    }
}
