package app.scanova.core.data.sync

import android.os.Build
import android.system.ErrnoException
import androidx.annotation.RequiresApi
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.data.export.ExportBitmaps
import app.scanova.core.data.export.PdfPages
import app.scanova.core.data.export.PdfRenderSizing
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Fallback for PDFs that [WrittenPdfImages] cannot read: draws every page with
 * Android's PDF reader ([PdfPages]) and stores it as a JPEG. Slower and not lossless, so
 * it is only used when the page images cannot be taken out of the file as they are.
 *
 * The PDF is decrypted into an anonymous in-memory file (`memfd`), never onto
 * storage. `memfd_create` is public API from Android 11, so older versions
 * return null (the document stays readable as a PDF; it just has no page images).
 */
internal class RenderedPdfImages(
    private val maxPdfBytes: Long = DEFAULT_MAX_PDF_BYTES,
) : PdfPageImages {

    override fun pages(open: () -> InputStream, onPage: (index: Int, jpeg: ByteArray) -> Unit): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val pdf = open().use { readBounded(it) } ?: return null
            render(pdf, onPage)
        } catch (e: IOException) {
            ScanovaLog.warn(TAG, "pdf_render_failed", e)
            null
        } catch (e: ErrnoException) {
            ScanovaLog.warn(TAG, "pdf_render_failed", e)
            null
        } catch (e: SecurityException) {
            // Password-protected PDF.
            ScanovaLog.warn(TAG, "pdf_render_refused", e)
            null
        } catch (e: IllegalStateException) {
            ScanovaLog.warn(TAG, "pdf_render_failed", e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun render(pdf: ByteArray, onPage: (Int, ByteArray) -> Unit): Int = PdfPages.fromMemory(pdf).use { pages ->
        for (index in 0 until pages.pageCount) {
            // 200 dpi keeps text sharp, bounded so one page stays small in memory.
            val points = pages.pointSize(index)
            val bitmap = pages.render(index, PdfRenderSizing.pixelSize(points.width, points.height, PdfRenderSizing.IMPORT_DPI, MAX_SIDE_PIXELS))
            val jpeg = try {
                ExportBitmaps.toJpeg(bitmap, JPEG_QUALITY)
            } finally {
                bitmap.recycle()
            }
            onPage(index, jpeg)
        }
        pages.pageCount
    }

    /** The whole PDF, or null when it is larger than this phone should hold in memory. */
    private fun readBounded(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n == -1) return out.toByteArray()
            total += n
            if (total > maxPdfBytes) return null
            out.write(buffer, 0, n)
        }
    }

    private companion object {
        const val TAG = "PageRestore"
        const val DEFAULT_MAX_PDF_BYTES = 64L * 1024 * 1024
        const val MAX_SIDE_PIXELS = 2400
        const val JPEG_QUALITY = 88
        const val BUFFER_BYTES = 64 * 1024
    }
}
