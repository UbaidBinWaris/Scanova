package app.scanova.core.data.export

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.Closeable

/**
 * Draws the pages of a PDF into bitmaps with Android's PDF reader.
 *
 * A decrypted document never touches storage: [fromMemory] puts the bytes in
 * an anonymous in-memory file (`memfd`, public API from Android 11) instead of
 * a file on disk. A PDF the user picked from their own files is opened from
 * its descriptor with [open].
 *
 * The reader has one page open at a time, hence the lock. Not thread-safe
 * beyond that; close it when done.
 */
class PdfPages private constructor(private val reader: PdfReader) : Closeable {

    val pageCount: Int get() = synchronized(reader) { reader.pageCount }

    /** Size of page [index] in PDF points (1/72 inch). */
    fun pointSize(index: Int): PixelSize = synchronized(reader) { reader.size(index) }

    /** Draws page [index] at exactly [size] pixels, on white (PDF pages have no background of their own). */
    fun render(index: Int, size: PixelSize): Bitmap = synchronized(reader) { reader.render(index, size) }

    override fun close() = synchronized(reader) { reader.close() }

    companion object {
        /** Whether a PDF held only in memory can be drawn on this phone (Android 11 and later). */
        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.R)
        val canOpenFromMemory: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

        /** Whether this phone can open a PDF that is locked, once it is given the password. */
        val canUnlock: Boolean get() = ModernPdf.isAvailable

        /**
         * Opens a PDF from a seekable [descriptor], which the reader then owns
         * (it is closed with this object, or right away if opening fails).
         *
         * @param password for a PDF that is locked; only used where [canUnlock].
         * @throws SecurityException the PDF is locked, and [password] is missing or wrong.
         * @throws java.io.IOException the file is not a PDF or is damaged.
         * @throws IllegalArgumentException the descriptor is not seekable.
         */
        fun open(descriptor: ParcelFileDescriptor, password: String? = null): PdfPages {
            val reader = try {
                // Lint cannot read the Android version out of `isAvailable`, only the version of the extension.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ModernPdf.isAvailable) {
                    ModernPdfReader.open(descriptor, password)
                } else {
                    BasicPdfReader(descriptor)
                }
            } catch (e: Exception) {
                runCatching { descriptor.close() }
                throw e
            }
            return PdfPages(reader)
        }

        /** Opens PDF bytes without writing them anywhere. Same exceptions as [open]. */
        @RequiresApi(Build.VERSION_CODES.R)
        fun fromMemory(pdf: ByteArray, password: String? = null): PdfPages = open(MemoryFile.of(pdf), password)
    }
}

/** Page [index] at exactly [size] pixels, on white. */
internal fun PdfReader.render(index: Int, size: PixelSize): Bitmap {
    val bitmap = createBitmap(size.width, size.height)
    bitmap.eraseColor(Color.WHITE)
    draw(index, bitmap)
    return bitmap
}
