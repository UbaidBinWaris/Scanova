package app.scanova.core.data.pdf

/** What a PDF gets on top of its page images. Nothing by default. */
class PdfExtras(
    /** Opens the file; null for no protection. */
    val password: String? = null,
    /** Drawn across the middle of every page. */
    val watermark: PdfStamp? = null,
    /** Numbers the pages "1 / [pageNumbersOf]"; null for none. */
    val pageNumbersOf: Int? = null,
) {
    companion object {
        val NONE = PdfExtras()
    }
}

/**
 * A see-through grey picture, one byte of opacity per pixel (row by row). A
 * picture and not text, so a watermark may be in any script without embedding a font.
 */
class PdfStamp(val width: Int, val height: Int, val opacity: ByteArray) {
    init {
        require(width > 0 && height > 0 && opacity.size == width * height) { "Stamp size does not match its data" }
    }
}

/**
 * A word and where it is on the page, as fractions (0..1) of the page's width
 * and height, measured from the top left.
 */
data class PdfWord(val text: String, val left: Float, val top: Float, val width: Float, val height: Float)
