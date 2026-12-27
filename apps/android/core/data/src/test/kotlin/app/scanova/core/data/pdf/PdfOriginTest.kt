package app.scanova.core.data.pdf

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import javax.imageio.ImageIO
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfOriginTest {

    private val scan = ByteArrayOutputStream().also { output ->
        val writer = PdfWriter(output, Instant.EPOCH, "Letter")
        writer.addJpegPage(tinyJpeg())
        writer.finish()
    }.toByteArray()

    @Test
    fun `a PDF made of page pictures is recognised`() {
        assertTrue(PdfOrigin.isMadeOfPages(ByteArrayInputStream(scan)))
    }

    @Test
    fun `the mark is found wherever a block ends`() {
        val mark = "/Producer (Scanova)".toByteArray()
        for (before in 64 * 1024 - mark.size - 1..64 * 1024 + 1) {
            assertTrue("mark after $before bytes", PdfOrigin.isMadeOfPages(ByteArrayInputStream(ByteArray(before) + mark)))
        }
        // A stream may give a few bytes at a time.
        assertTrue(PdfOrigin.isMadeOfPages(DrippingStream(scan)))
    }

    @Test
    fun `a PDF from elsewhere is not`() {
        assertFalse(PdfOrigin.isMadeOfPages(ByteArrayInputStream("%PDF-1.7 << /Producer (Something else) >>".toByteArray())))
        assertFalse(PdfOrigin.isMadeOfPages(ByteArrayInputStream(ByteArray(0))))
    }

    private fun tinyJpeg(): ByteArray = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(20, 30, BufferedImage.TYPE_INT_RGB), "jpg", it)
    }.toByteArray()

    private class DrippingStream(bytes: ByteArray) : InputStream() {
        private val source = ByteArrayInputStream(bytes)
        override fun read(): Int = source.read()
        override fun read(target: ByteArray, offset: Int, length: Int): Int = source.read(target, offset, minOf(length, 7))
    }
}
