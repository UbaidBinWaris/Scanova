package app.scanova.core.data.pdf

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Instant
import javax.imageio.ImageIO
import kotlin.math.abs
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Password, selectable text, watermark and page numbers, read back with PDFBox. */
class PdfExtrasTest {

    private val createdAt = Instant.parse("2026-12-26T09:30:00Z")
    private val page = jpeg(600, 800, Color.WHITE)

    private fun jpeg(width: Int, height: Int, color: Color): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            this.color = color
            fillRect(0, 0, width, height)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun pdf(extras: PdfExtras, pages: Int = 1, words: List<PdfWord> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = PdfWriter(out, createdAt, "Lease — کرایہ", extras)
        repeat(pages) { writer.addJpegPage(page, words) }
        writer.finish()
        return out.toByteArray()
    }

    private fun textOf(document: PDDocument): String = PDFTextStripper().getText(document).trim()

    private fun imageOf(document: PDDocument): ByteArray {
        val resources = document.getPage(0).resources
        val name = resources.xObjectNames.first { it.name == "Im0" }
        return (resources.getXObject(name) as PDImageXObject).stream.createInputStream(listOf("DCTDecode")).readBytes()
    }

    // ── Password ────────────────────────────────────────────────────────

    @Test
    fun `a protected PDF opens with its password and nothing else`() {
        val bytes = pdf(PdfExtras(password = "correct horse"))

        assertThrows(InvalidPasswordException::class.java) { Loader.loadPDF(bytes).close() }
        assertThrows(InvalidPasswordException::class.java) { Loader.loadPDF(bytes, "Correct horse").close() }
        Loader.loadPDF(bytes, "correct horse").use { document ->
            assertTrue(document.isEncrypted)
            assertEquals("Lease — کرایہ", document.documentInformation.title)
            assertEquals("Scanova", document.documentInformation.producer)
            assertEquals(createdAt.toEpochMilli(), document.documentInformation.creationDate.timeInMillis)
            assertArrayEquals(page, imageOf(document))
        }
    }

    @Test
    fun `passwords may be in any script and of any length`() {
        for (password in listOf("پاس ورڈ", "ß€漢字", "x".repeat(64), "漢".repeat(64))) {
            Loader.loadPDF(pdf(PdfExtras(password = password)), password).use { assertEquals(1, it.numberOfPages) }
        }
    }

    @Test
    fun `nothing readable is left in a protected PDF`() {
        val words = listOf(PdfWord("Confidential", 0.1f, 0.1f, 0.3f, 0.03f))
        val text = pdf(PdfExtras(password = "secret"), words = words).toString(Charsets.ISO_8859_1)

        for (leak in listOf("Scanova", "20261226", "/Im0 Do", "BT 3 Tr", "secret", "JFIF")) {
            assertFalse("$leak is readable", text.contains(leak))
        }
    }

    @Test
    fun `the same document is never encrypted the same way twice`() {
        val first = pdf(PdfExtras(password = "secret")).toString(Charsets.ISO_8859_1)
        val second = pdf(PdfExtras(password = "secret")).toString(Charsets.ISO_8859_1)

        val key = Regex("/UE <([0-9A-Fa-f]+)>")
        assertFalse(key.find(first)!!.groupValues[1] == key.find(second)!!.groupValues[1])
    }

    // ── Selectable text ─────────────────────────────────────────────────

    @Test
    fun `words can be selected in their order and lie where they are printed`() {
        val words = listOf(
            PdfWord("Monthly", 0.10f, 0.10f, 0.20f, 0.03f),
            PdfWord("rent:", 0.32f, 0.10f, 0.12f, 0.03f),
            PdfWord("€1,250", 0.46f, 0.10f, 0.15f, 0.03f),
            PdfWord("(due)", 0.10f, 0.20f, 0.12f, 0.03f),
        )
        Loader.loadPDF(pdf(PdfExtras.NONE, words = words)).use { document ->
            assertEquals("Monthly rent: €1,250\n(due)", textOf(document).lines().joinToString("\n") { it.trim() })

            val letters = mutableListOf<TextPosition>()
            object : PDFTextStripper() {
                override fun processTextPosition(text: TextPosition) {
                    letters += text
                    super.processTextPosition(text)
                }
            }.getText(document)
            val box = document.getPage(0).mediaBox
            val first = letters.first { it.unicode == "M" }
            val last = letters.first { it.unicode == "y" }
            assertEquals(0.10f, first.xDirAdj / box.width, 0.005f)
            assertEquals(0.30f, (last.xDirAdj + last.widthDirAdj) / box.width, 0.005f)
            assertTrue("baseline within the word", first.yDirAdj / box.height in 0.10f..0.13f)
        }
    }

    @Test
    fun `words whose boxes touch stay two words`() {
        val words = listOf(PdfWord("between", 0.10f, 0.10f, 0.121f, 0.02f), PdfWord("the", 0.22f, 0.10f, 0.05f, 0.02f))
        Loader.loadPDF(pdf(PdfExtras.NONE, words = words)).use { document ->
            val letters = mutableListOf<TextPosition>()
            object : PDFTextStripper() {
                override fun processTextPosition(text: TextPosition) {
                    if (text.unicode.isNotBlank()) letters += text
                }
            }.getText(document)
            val end = letters[6].xDirAdj + letters[6].widthDirAdj
            assertTrue("gap is ${letters[7].xDirAdj - end}", letters[7].xDirAdj - end > 0.15f * 0.02f * document.getPage(0).mediaBox.height)
        }
    }

    @Test
    fun `the text is invisible`() {
        val words = listOf(PdfWord("Hidden", 0.1f, 0.4f, 0.8f, 0.2f))
        Loader.loadPDF(pdf(PdfExtras.NONE, words = words)).use { document ->
            assertTrue(darkest(PDFRenderer(document).renderImage(0)) > 250)
        }
    }

    @Test
    fun `letters the font does not have are left out without losing the rest`() {
        val words = listOf(PdfWord("漢字", 0.1f, 0.1f, 0.2f, 0.03f), PdfWord("a漢b", 0.1f, 0.2f, 0.2f, 0.03f), PdfWord("ok", 0.1f, 0.3f, 0f, 0.03f))
        Loader.loadPDF(pdf(PdfExtras.NONE, words = words)).use { assertEquals("ab", textOf(it)) }
    }

    // ── Page numbers and watermark ──────────────────────────────────────

    @Test
    fun `pages are numbered`() {
        Loader.loadPDF(pdf(PdfExtras(pageNumbersOf = 3), pages = 3)).use { document ->
            assertEquals(listOf("1 / 3", "2 / 3", "3 / 3"), textOf(document).lines().map { it.trim() }.filter { it.isNotEmpty() })
            val image = PDFRenderer(document).renderImage(1)
            val bottom = image.getSubimage(0, image.height - 30, image.width, 30)
            assertTrue("a number is drawn", darkest(bottom) < 120)
        }
    }

    @Test
    fun `pages with invisible text have visible numbers`() {
        val words = listOf(PdfWord("Rent", 0.1f, 0.1f, 0.2f, 0.03f))
        Loader.loadPDF(pdf(PdfExtras(pageNumbersOf = 1), words = words)).use { document ->
            val image = PDFRenderer(document).renderImage(0)
            assertTrue("the number is drawn", darkest(image.getSubimage(0, image.height - 30, image.width, 30)) < 120)
            assertTrue("the text is not", darkest(image.getSubimage(0, 0, image.width, image.height / 2)) > 250)
        }
    }

    @Test
    fun `a watermark lies across the middle of every page and lets the page through`() {
        val stamp = PdfStamp(200, 40, ByteArray(200 * 40) { 61 })
        Loader.loadPDF(pdf(PdfExtras(watermark = stamp), pages = 2)).use { document ->
            for (index in 0..1) {
                val image = PDFRenderer(document).renderImage(index)
                val middle = Color(image.getRGB(image.width / 2, image.height / 2)).red
                assertTrue("middle is $middle", middle in 190..235)
                assertTrue("corner stays clean", Color(image.getRGB(image.width - 5, image.height - 5)).red > 250)
                // Along the rising diagonal, from the bottom left to the top right.
                assertTrue(abs(Color(image.getRGB(image.width * 3 / 4, image.height / 4)).red - middle) < 6)
                assertTrue(Color(image.getRGB(image.width / 4, image.height / 4)).red > 250)
            }
        }
    }

    @Test
    fun `everything together still opens`() {
        val stamp = PdfStamp(20, 4, ByteArray(80) { 61 })
        val words = listOf(PdfWord("Total", 0.1f, 0.1f, 0.2f, 0.03f))
        val bytes = pdf(PdfExtras("pw", stamp, 2), pages = 2, words = words)

        Loader.loadPDF(bytes, "pw").use { document ->
            assertEquals(2, document.numberOfPages)
            assertTrue(textOf(document).contains("Total"))
            assertTrue(textOf(document).contains("2 / 2"))
            assertArrayEquals(page, imageOf(document))
        }
    }

    private fun darkest(image: BufferedImage): Int =
        (0 until image.height).minOf { y -> (0 until image.width).minOf { x -> Color(image.getRGB(x, y)).green } }
}
