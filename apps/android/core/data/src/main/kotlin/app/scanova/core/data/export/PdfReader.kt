package app.scanova.core.data.export

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.system.Os
import android.system.OsConstants
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import java.io.Closeable
import java.io.FileDescriptor
import java.io.OutputStream

/** What drawing a PDF needs from Android's readers. Only one page is open at a time; not thread-safe. */
internal interface PdfReader : Closeable {
    val pageCount: Int

    /** Size of page [index] in PDF points (1/72 inch). */
    fun size(index: Int): PixelSize

    /** Draws page [index] over all of [bitmap]. */
    fun draw(index: Int, bitmap: Bitmap)
}

/** The reader every Android version has. It cannot open a PDF that is locked with a password. */
internal class BasicPdfReader(descriptor: ParcelFileDescriptor) : PdfReader {
    private val renderer = PdfRenderer(descriptor)

    override val pageCount: Int get() = renderer.pageCount

    override fun size(index: Int): PixelSize = renderer.openPage(index).use { PixelSize(it.width, it.height) }

    override fun draw(index: Int, bitmap: Bitmap) =
        renderer.openPage(index).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }

    override fun close() = renderer.close()
}

/**
 * The reader Android 12 and later get with their system updates. It also opens
 * PDFs with a password, and draws what is filled in on a form, which
 * [BasicPdfReader] leaves out before Android 15.
 */
@RequiresApi(Build.VERSION_CODES.S)
@RequiresExtension(extension = Build.VERSION_CODES.S, version = ModernPdf.EXTENSION)
internal class ModernPdfReader(val renderer: PdfRendererPreV) : PdfReader {

    override val pageCount: Int get() = renderer.pageCount

    override fun size(index: Int): PixelSize = renderer.openPage(index).use { PixelSize(it.width, it.height) }

    override fun draw(index: Int, bitmap: Bitmap) = renderer.openPage(index).use { page ->
        val params = RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).setRenderFlags(ANNOTATIONS).build()
        page.render(bitmap, null, null, params)
    }

    override fun close() = renderer.close()

    companion object {
        /**
         * What other apps wrote, stamped or highlighted on a page belongs to it. A phone
         * that cannot draw one of these yet ignores its flag.
         */
        @SuppressLint("InlinedApi")
        private const val ANNOTATIONS = RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS or
            RenderParams.FLAG_RENDER_FREETEXT_ANNOTATIONS or RenderParams.FLAG_RENDER_STAMP_ANNOTATIONS

        fun open(descriptor: ParcelFileDescriptor, password: String?): ModernPdfReader {
            val params = LoadParams.Builder().apply { if (password != null) setPassword(password) }.build()
            return ModernPdfReader(PdfRendererPreV(descriptor, params))
        }
    }
}

/** Whether this phone has [ModernPdfReader]: Android 12 or later with its system updates of 2024. */
internal object ModernPdf {
    /** The version of the "S" SDK extension that brought `PdfRendererPreV`. */
    const val EXTENSION = 13

    @get:ChecksSdkIntAtLeast(extension = Build.VERSION_CODES.S, api = EXTENSION)
    val isAvailable: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= EXTENSION
}

/** A file that exists only in memory (`memfd`), for Android's PDF classes, which want a seekable descriptor. */
@RequiresApi(Build.VERSION_CODES.R)
internal object MemoryFile {

    /** [bytes] as a file, ready to be read from its start. The caller (or who it is handed to) closes it. */
    fun of(bytes: ByteArray): ParcelFileDescriptor = create { memory ->
        var written = 0
        while (written < bytes.size) written += Os.write(memory, bytes, written, bytes.size - written)
        Os.lseek(memory, 0, OsConstants.SEEK_SET)
    }

    /** Has [write] fill an empty file (and close the descriptor it is given), then copies it to [output]. */
    fun copy(output: OutputStream, write: (ParcelFileDescriptor) -> Unit) {
        val memory = create { }
        ParcelFileDescriptor.AutoCloseInputStream(memory).use { input ->
            write(memory.dup())
            // Both descriptors share one position.
            Os.lseek(memory.fileDescriptor, 0, OsConstants.SEEK_SET)
            input.copyTo(output)
        }
    }

    private fun create(prepare: (FileDescriptor) -> Unit): ParcelFileDescriptor {
        val memory = Os.memfd_create("scanova-pdf", 0)
        return try {
            prepare(memory)
            ParcelFileDescriptor.dup(memory)
        } finally {
            Os.close(memory)
        }
    }
}
