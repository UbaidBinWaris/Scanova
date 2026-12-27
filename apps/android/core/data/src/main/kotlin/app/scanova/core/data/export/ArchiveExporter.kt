package app.scanova.core.data.export

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.model.Document
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What came of saving everything. */
data class ArchiveSummary(
    /** Documents that are completely in the archive. */
    val saved: Int,
    /** Titles of the documents that are missing in it, or not complete. */
    val problems: List<String>,
)

/**
 * The whole library as one ZIP: every document's PDF in its folder, and a table with what a
 * PDF cannot carry. The trash is left out. It works without an account and offline; what is
 * only on the server is downloaded on the way.
 *
 * The archive goes straight to its destination, one document at a time: nothing is decrypted
 * onto the phone's own storage, and its size does not matter. A document that cannot be read
 * does not cost the user the rest; it is named in the archive and in the [ArchiveSummary].
 */
class ArchiveExporter internal constructor(
    private val documents: suspend (withPrivate: Boolean) -> List<Document>,
    private val readPdf: suspend (id: String, block: suspend (InputStream) -> Unit) -> AppResult<Unit>,
    private val dispatchers: AppDispatchers,
    private val clock: TimeSource,
) {
    /**
     * Writes the archive to [output] and closes it. Fails only when [output] cannot take it. What
     * was written until then, or until the caller was cancelled, cannot be opened: an archive that
     * opens is always finished.
     *
     * @param withPrivate also the private folder; its documents get one of their own in the archive
     * @param onProgress how many of how many documents are done
     */
    suspend fun writeTo(
        output: OutputStream,
        withPrivate: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit,
    ): AppResult<ArchiveSummary> =
        withContext(dispatchers.io) {
            try {
                Destination(output).use { destination ->
                    val zip = ZipOutputStream(destination.buffered(BUFFER_BYTES), Charsets.UTF_8)
                    // PDFs are compressed already: trying again only costs time and battery.
                    zip.setLevel(Deflater.NO_COMPRESSION)
                    val summary = write(zip, destination, documents(withPrivate), onProgress)
                    zip.finish()
                    zip.flush()
                    AppResult.Success(summary)
                }
            } catch (e: IOException) {
                ScanovaLog.warn(TAG, "write_failed", e)
                AppResult.Failure(AppError.Unexpected("save_failed"))
            } catch (e: SecurityException) {
                // The app that owns the destination withdrew the permission to write.
                ScanovaLog.warn(TAG, "write_denied", e)
                AppResult.Failure(AppError.Unexpected("save_failed"))
            }
        }

    private suspend fun write(
        zip: ZipOutputStream,
        destination: Destination,
        library: List<Document>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): ArchiveSummary {
        val names = ArchiveNames(taken = listOf(LIST_FILE_NAME, PROBLEMS_FILE_NAME))
        val archived = mutableListOf<ArchivedDocument>()
        var lostConnections = 0
        library.forEachIndexed { index, document ->
            currentCoroutineContext().ensureActive()
            onProgress(index, library.size)
            // Without a connection every further try only makes the user wait for nothing.
            val reachable = document.storedOnDevice || lostConnections < MAX_LOST_CONNECTIONS
            val added = if (reachable) add(zip, destination, document, names) else Added.Failed(AppError.NoConnection)
            when (added) {
                is Added.Complete -> archived += ArchivedDocument(document, added.file, problem = null)
                is Added.Partly -> archived += ArchivedDocument(document, added.file, ArchiveProblem.DAMAGED)
                is Added.Failed -> archived += ArchivedDocument(document, file = null, problem = added.error.asProblem())
                // Deleted while the archive was written.
                Added.Gone -> Unit
            }
            if (!document.storedOnDevice) {
                lostConnections = if ((added as? Added.Failed)?.error == AppError.NoConnection) lostConnections + 1 else 0
            }
        }
        onProgress(library.size, library.size)

        zip.putFile(LIST_FILE_NAME, documentList(archived))
        problemList(archived)?.let { zip.putFile(PROBLEMS_FILE_NAME, it) }
        val problems = archived.filter { it.problem != null }.map { it.document.title }
        ScanovaLog.info(TAG, "written documents=${archived.size} problems=${problems.size}")
        return ArchiveSummary(saved = archived.size - problems.size, problems = problems)
    }

    private sealed interface Added {
        data class Complete(val file: String) : Added

        data class Partly(val file: String) : Added

        data class Failed(val error: AppError) : Added

        data object Gone : Added
    }

    private suspend fun add(zip: ZipOutputStream, destination: Destination, document: Document, names: ArchiveNames): Added {
        var file: String? = null
        val copyIntoArchive: suspend (InputStream) -> Unit = { input ->
            // The first bytes prove that the file can be decrypted; only then it gets a place in the archive.
            val buffer = ByteArray(BUFFER_BYTES)
            var count = input.read(buffer)
            val path = names.pdf(if (document.isPrivate) PRIVATE_FOLDER_NAME else document.folder, document.title)
            file = path
            zip.putNextEntry(entry(path, document.capturedAt))
            while (count >= 0) {
                currentCoroutineContext().ensureActive()
                zip.write(buffer, 0, count)
                count = input.read(buffer)
            }
        }
        var result = readPdf(document.id, copyIntoArchive)
        // A sync may just have replaced the file that was about to be opened.
        if (result is AppResult.Failure && result.error == AppError.LocalStorage && file == null && !destination.failed) {
            result = readPdf(document.id, copyIntoArchive)
        }
        if (destination.failed) throw IOException("destination_failed")
        val path = file
        if (path != null) zip.closeEntry()
        return when (result) {
            is AppResult.Success -> if (path != null) Added.Complete(path) else Added.Failed(AppError.LocalStorage)
            is AppResult.Failure -> when {
                path != null -> Added.Partly(path)
                result.error == AppError.NotFound -> Added.Gone
                else -> Added.Failed(result.error)
            }
        }
    }

    private fun AppError.asProblem(): ArchiveProblem = when (this) {
        AppError.LocalStorage, is AppError.Unexpected -> ArchiveProblem.UNREADABLE
        else -> ArchiveProblem.NOT_DOWNLOADED
    }

    private fun ZipOutputStream.putFile(name: String, content: ByteArray) {
        putNextEntry(entry(name, clock.now()))
        write(content)
        closeEntry()
    }

    private fun entry(name: String, modifiedAt: Instant): ZipEntry = ZipEntry(name).apply { time = modifiedAt.toEpochMilli() }

    /** Remembers that writing failed: a document that cannot be read is an [IOException] just the same. */
    private class Destination(out: OutputStream) : FilterOutputStream(out) {
        var failed = false
            private set

        override fun write(b: Int) = remember { out.write(b) }

        override fun write(b: ByteArray, off: Int, len: Int) = remember { out.write(b, off, len) }

        override fun flush() = remember { out.flush() }

        private inline fun remember(write: () -> Unit) {
            try {
                write()
            } catch (e: IOException) {
                failed = true
                throw e
            }
        }
    }

    companion object {
        private const val TAG = "Archive"
        private const val BUFFER_BYTES = 64 * 1024
        private const val MAX_LOST_CONNECTIONS = 2

        /** Where the private documents are in the archive, so nobody hands them on without noticing. */
        internal const val PRIVATE_FOLDER_NAME = "Private"

        const val MIME_TYPE = "application/zip"

        /** The name to suggest for an archive made on [day]. */
        fun fileName(day: LocalDate): String = "Scanova $day.zip"
    }
}
