package app.scanova.core.data.pdf

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.DeflaterOutputStream

/**
 * Writes a PDF in which every page is one full-page JPEG.
 *
 * The JPEG bytes are embedded as they are (`/DCTDecode`), so a page costs
 * exactly the size of its image and is not recompressed. Android's own
 * `PdfDocument` stores bitmaps losslessly, which makes a photographed page many
 * megabytes; that is why this small writer exists.
 *
 * Everything is streamed to [output] as it is produced, and the only state kept
 * is the byte offset of each object for the cross-reference table. The caller
 * passes an encrypting stream, so the PDF never exists unencrypted on disk.
 * [extras] are for copies that leave the app; the stored PDF has none.
 *
 * Usage: [addJpegPage] for each page in order, then [finish] exactly once.
 */
class PdfWriter(
    private val output: OutputStream,
    private val createdAt: Instant,
    private val title: String? = null,
    private val extras: PdfExtras = PdfExtras.NONE,
) {
    private val encryption = extras.password?.let(::PdfEncryption)
    private var position = 0L
    private val offsets = mutableMapOf<Int, Long>()
    private val pageObjects = mutableListOf<Int>()
    private var nextObject = FIRST_FREE_OBJECT
    private var finished = false

    init {
        // The second line is a comment of four bytes above 127, the conventional
        // signal to transfer tools that the file is binary.
        write(if (encryption == null) "%PDF-1.7\n" else "%PDF-2.0\n")
        write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
    }

    /** Objects used by every page, written once with the first page. */
    private val shared: SharedObjects by lazy(LazyThreadSafetyMode.NONE, ::writeSharedObjects)

    /**
     * Appends a page showing [jpeg] edge to edge, with [words] lying invisibly
     * over it so its text can be searched, selected and read aloud. Throws if
     * [jpeg] is not an embeddable JPEG.
     */
    fun addJpegPage(jpeg: ByteArray, words: List<PdfWord> = emptyList()) {
        check(!finished) { "PDF already finished" }
        val info = JpegInfo.read(jpeg) ?: throw IllegalArgumentException("Page image is not a supported JPEG")
        val (pageWidth, pageHeight) = pageSize(info)

        val image = nextObject++
        val content = nextObject++
        val page = nextObject++

        val colorSpace = when (info.components) {
            1 -> "/DeviceGray"
            4 -> "/DeviceCMYK"
            else -> "/DeviceRGB"
        }
        // Adobe-style CMYK JPEGs store inverted values; the Decode array flips them back.
        val decode = if (info.components == 4) " /Decode [1 0 1 0 1 0 1 0]" else ""
        writeStream(
            image,
            "/Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} " +
                "/ColorSpace $colorSpace /BitsPerComponent 8 /Filter /DCTDecode$decode",
            jpeg,
        )

        // Scale the unit square the image occupies up to the whole page.
        val drawing = StringBuilder("q ${number(pageWidth)} 0 0 ${number(pageHeight)} 0 0 cm /Im0 Do Q\n")
        val resources = StringBuilder("/XObject << /Im0 $image 0 R")
        extras.watermark?.let { stamp ->
            resources.append(" /Mark ${shared.watermark} 0 R")
            drawing.append(PdfOverlays.watermark(stamp, pageWidth, pageHeight))
        }
        resources.append(" >>")
        if (words.isNotEmpty()) drawing.append(PdfOverlays.invisibleText(words, pageWidth, pageHeight))
        extras.pageNumbersOf?.let { total ->
            resources.append(" /ExtGState << /Veil ${shared.veil} 0 R >>")
            drawing.append(PdfOverlays.pageNumber("${pageObjects.size + 1} / $total", pageWidth))
        }
        if (words.isNotEmpty() || extras.pageNumbersOf != null) {
            resources.append(" /Font << /Text ${shared.textFont} 0 R /Label ${shared.labelFont} 0 R >>")
        }
        writeStream(content, "", drawing.toString().toByteArray(Charsets.US_ASCII))

        beginObject(page)
        write(
            "<< /Type /Page /Parent $PAGES_OBJECT 0 R /MediaBox [0 0 ${number(pageWidth)} ${number(pageHeight)}] " +
                "/Resources << $resources >> /Contents $content 0 R >>\nendobj\n",
        )
        pageObjects += page
    }

    /** Writes the document structure and the cross-reference table. Does not close [output]. */
    fun finish() {
        check(!finished) { "PDF already finished" }
        check(pageObjects.isNotEmpty()) { "A PDF needs at least one page" }
        finished = true

        beginObject(CATALOG_OBJECT)
        write("<< /Type /Catalog /Pages $PAGES_OBJECT 0 R >>\nendobj\n")

        beginObject(PAGES_OBJECT)
        write("<< /Type /Pages /Count ${pageObjects.size} /Kids [${pageObjects.joinToString(" ") { "$it 0 R" }}] >>\nendobj\n")

        beginObject(INFO_OBJECT)
        val titleEntry = title?.takeIf { it.isNotBlank() }?.let { " /Title ${textString(it)}" }.orEmpty()
        write("<< /Producer ${asciiString(PdfOrigin.PRODUCER)} /CreationDate ${asciiString(pdfDate(createdAt))}$titleEntry >>\nendobj\n")

        val objectCount = nextObject
        val xrefOffset = position
        val xref = StringBuilder("xref\n0 $objectCount\n")
        // Each entry is exactly 20 bytes: 10-digit offset, 5-digit generation, flag, CR LF.
        xref.append("0000000000 65535 f\r\n")
        for (number in 1 until objectCount) {
            val offset = offsets[number] ?: error("Object $number was never written")
            xref.append(String.format(Locale.ROOT, "%010d 00000 n\r\n", offset))
        }
        write(xref.toString())
        val protection = encryption?.let {
            val id = ByteArray(FILE_ID_BYTES).also(SecureRandom()::nextBytes).toPdfHex()
            " /Encrypt ${it.dictionary} /ID [$id $id]"
        }.orEmpty()
        write("trailer\n<< /Size $objectCount /Root $CATALOG_OBJECT 0 R /Info $INFO_OBJECT 0 R$protection >>\n")
        write("startxref\n$xrefOffset\n%%EOF\n")
        output.flush()
    }

    /** The objects every page refers to; 0 for those this document does not use. */
    private class SharedObjects(val textFont: Int, val labelFont: Int, val veil: Int, val watermark: Int)

    private fun writeSharedObjects(): SharedObjects {
        fun plain(dictionary: String): Int = nextObject++.also {
            beginObject(it)
            write("<< $dictionary >>\nendobj\n")
        }
        val watermark = extras.watermark?.let { stamp ->
            val opacity = nextObject++
            val dimensions = "/Type /XObject /Subtype /Image /Width ${stamp.width} /Height ${stamp.height} " +
                "/ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode"
            writeStream(opacity, dimensions, deflate(stamp.opacity))
            nextObject++.also {
                writeStream(it, "$dimensions /SMask $opacity 0 R", deflate(ByteArray(stamp.opacity.size) { WATERMARK_GREY }))
            }
        }
        return SharedObjects(
            // Courier: every letter is equally wide, so a word is fitted to its place by one factor.
            textFont = plain("/Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding"),
            labelFont = plain("/Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding"),
            veil = plain("/Type /ExtGState /ca 0.75"),
            watermark = watermark ?: 0,
        )
    }

    private fun writeStream(number: Int, entries: String, data: ByteArray) {
        val stored = encryption?.encrypt(data) ?: data
        beginObject(number)
        write("<< $entries${if (entries.isEmpty()) "" else " "}/Length ${stored.size} >>\nstream\n")
        write(stored)
        write("\nendstream\nendobj\n")
    }

    private fun deflate(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(data) } }.toByteArray()

    private fun beginObject(number: Int) {
        offsets[number] = position
        write("$number 0 obj\n")
    }

    private fun write(text: String) = write(text.toByteArray(Charsets.US_ASCII))

    private fun write(bytes: ByteArray) {
        output.write(bytes)
        position += bytes.size
    }

    private fun number(value: Double): String = PdfOverlays.number(value)

    /** PDF text string: UTF-16BE with a byte-order mark, written as a hex string so any script is safe. */
    private fun textString(text: String): String {
        val bytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.take(MAX_TITLE_LENGTH).toByteArray(Charsets.UTF_16BE)
        return (encryption?.encrypt(bytes) ?: bytes).toPdfHex()
    }

    /** A string of plain letters and digits. */
    private fun asciiString(text: String): String =
        encryption?.encrypt(text.toByteArray(Charsets.US_ASCII))?.toPdfHex() ?: "($text)"

    private fun pdfDate(instant: Instant): String =
        "D:" + DATE_FORMAT.format(instant.atOffset(ZoneOffset.UTC)) + "Z"

    companion object {
        private const val CATALOG_OBJECT = 1
        private const val PAGES_OBJECT = 2
        private const val INFO_OBJECT = 3
        private const val FIRST_FREE_OBJECT = 4
        private const val MAX_TITLE_LENGTH = 200
        private const val FILE_ID_BYTES = 16
        private const val WATERMARK_GREY: Byte = 0x50
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)

        /** Short side of A4 in PDF points (1/72 inch). */
        private const val A4_SHORT_SIDE = 595.28

        /**
         * The page takes the image's proportions, with its shorter side as wide
         * as A4. Printing then scales it to whatever paper is in the printer.
         */
        internal fun pageSize(info: JpegInfo): Pair<Double, Double> =
            if (info.width <= info.height) {
                A4_SHORT_SIDE to A4_SHORT_SIDE * info.height / info.width
            } else {
                A4_SHORT_SIDE * info.width / info.height to A4_SHORT_SIDE
            }
    }
}
