package app.scanova.core.data.pdf

import java.io.InputStream

/** Tells PDFs that [PdfWriter] made of page pictures from those that came from elsewhere, such as a filled-in form. */
internal object PdfOrigin {
    /** What [PdfWriter] leaves in every PDF. */
    const val PRODUCER = "Scanova"
    private val MARK = "/Producer ($PRODUCER)".toByteArray(Charsets.US_ASCII)
    private const val BLOCK = 64 * 1024

    /** Reads [pdf] to its end or to the mark, a block at a time. Does not close it. */
    fun isMadeOfPages(pdf: InputStream): Boolean {
        val block = ByteArray(BLOCK)
        var filled = 0
        while (true) {
            val read = pdf.read(block, filled, block.size - filled)
            if (read < 0) return false
            filled += read
            if (block.containsMark(filled)) return true
            // The mark may lie across two blocks.
            val kept = minOf(filled, MARK.size - 1)
            block.copyInto(block, 0, filled - kept, filled)
            filled = kept
        }
    }

    private fun ByteArray.containsMark(end: Int): Boolean =
        (0..end - MARK.size).any { start -> MARK.indices.all { this[start + it] == MARK[it] } }
}
