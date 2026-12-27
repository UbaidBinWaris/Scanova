package app.scanova.feature.documents.viewer

import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import app.scanova.core.data.export.PdfPages
import app.scanova.core.data.export.PixelSize
import java.io.Closeable
import kotlin.math.roundToInt

/**
 * A decrypted PDF as the viewer shows it, without it ever touching storage
 * ([PdfPages.fromMemory], which needs Android 11: that is why previewing
 * documents from other devices needs that version).
 */
@RequiresApi(Build.VERSION_CODES.R)
internal class InMemoryPdf(pdf: ByteArray) : Closeable {
    private val pages = PdfPages.fromMemory(pdf)

    /** Width divided by height of each page. */
    fun aspectRatios(): List<Float> = (0 until pages.pageCount).map { index ->
        pages.pointSize(index).let { if (it.height > 0) it.width.toFloat() / it.height else 1f }
    }

    /** Draws one page [width] pixels wide. */
    fun render(index: Int, width: Int): Bitmap {
        val points = pages.pointSize(index)
        val height = (width.toFloat() * points.height / points.width).roundToInt().coerceAtLeast(1)
        return pages.render(index, PixelSize(width, height))
    }

    override fun close() = pages.close()
}
