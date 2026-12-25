package app.scanova.feature.tools.share

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import app.scanova.core.common.log.ScanovaLog
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Hands a finished PDF to Android's print screen, which shows the preview,
 * finds printers and can also save the result. The system reads the file while
 * its own screen is open, so [onFinished] and not the return from [print] says
 * when the copy may be deleted.
 */
internal class PdfPrintAdapter(
    private val file: File,
    private val pageCount: Int,
    private val onFinished: () -> Unit,
) : PrintDocumentAdapter() {

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(file.name)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(pageCount)
            .build()
        // The printer fits the pages to its paper: another paper size does not change the file.
        callback.onLayoutFinished(info, oldAttributes == null)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        thread(name = "print-copy") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                }
                if (cancellationSignal?.isCanceled == true) {
                    callback.onWriteCancelled()
                } else {
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                }
            } catch (e: IOException) {
                ScanovaLog.warn(TAG, "print_copy_failed", e)
                callback.onWriteFailed(null)
            }
        }
    }

    override fun onFinish() = onFinished()

    companion object {
        private const val TAG = "Print"

        fun isSupported(context: Context): Boolean =
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PRINTING)

        /** Opens the print screen. False when this phone has none. */
        fun print(activity: Activity, adapter: PdfPrintAdapter): Boolean {
            val manager = activity.getSystemService(PrintManager::class.java) ?: return false
            return try {
                manager.print(adapter.file.name, adapter, null)
                true
            } catch (e: RuntimeException) {
                ScanovaLog.warn(TAG, "print_unavailable", e)
                false
            }
        }
    }
}
