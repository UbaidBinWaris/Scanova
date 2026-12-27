package app.scanova.core.data.documents

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.DocumentContent
import app.scanova.core.data.model.DocumentPage
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.reminders.Reminders
import app.scanova.core.data.storage.DocumentFiles
import app.scanova.core.data.storage.ExportFiles
import app.scanova.core.data.storage.FileNames
import app.scanova.core.data.sync.SyncEvent
import app.scanova.core.data.sync.SyncOutcome
import app.scanova.core.data.sync.SyncRunner
import app.scanova.core.data.sync.SyncScheduler
import app.scanova.core.data.sync.SyncStateMachine
import app.scanova.core.data.util.normalizeTags
import app.scanova.core.database.dao.DocumentDao
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.network.ScanovaRemote
import app.scanova.core.security.file.EncryptedFileStore
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** The user's documents: the local, encrypted library and its link to the server. */
interface DocumentRepository {
    /** Documents matching [query] (all of them when it is blank), newest first. Never a private one. */
    fun observeDocuments(query: String): Flow<List<Document>>

    /** The same for the private folder. Only to be shown while [PrivateAccess] is open. */
    fun observePrivateDocuments(query: String): Flow<List<Document>>

    /** The ids of all private documents, in the trash or not: to know what to ask an unlock for. */
    fun observePrivateIds(): Flow<Set<String>>

    /** The library as it is now, with what is in the documents. Never a private one. */
    suspend fun contents(): AppResult<List<DocumentContent>>

    fun observeDocument(id: String): Flow<Document?>

    /**
     * Page images of a document. Documents from the server get theirs in the
     * background after a sync (page restore); until then the list is empty.
     */
    fun observePages(id: String): Flow<List<DocumentPage>>

    /** Number of documents with something still to be sent to the server. */
    fun observePendingSyncCount(): Flow<Int>

    suspend fun rename(id: String, title: String): AppResult<Unit>

    suspend fun setTags(id: String, tags: List<String>): AppResult<Unit>

    /** The folders in use, A to Z. A folder exists while a document is in it. */
    fun observeFolders(): Flow<List<String>>

    /** The documents in the trash, most recently trashed first. Never a private one. */
    fun observeTrash(): Flow<List<Document>>

    /** The private documents in the trash. Only to be shown while [PrivateAccess] is open. */
    fun observePrivateTrash(): Flow<List<Document>>

    /** Files the document in [folder], or takes it out of its folder when that is blank. */
    suspend fun setFolder(id: String, folder: String): AppResult<Unit>

    suspend fun setFavorite(id: String, favorite: Boolean): AppResult<Unit>

    /**
     * Moves the document into the private folder, or out of it. In there it is no longer shared
     * with anyone: the server takes it out of shared folders and links.
     */
    suspend fun setPrivate(id: String, isPrivate: Boolean): AppResult<Unit>

    /** Writes the document's note, or removes it when [note] is blank. */
    suspend fun setNote(id: String, note: String): AppResult<Unit>

    /**
     * Sets the document's reminder, or removes it when null. The person who sets it knows what
     * is due today, so this phone first speaks up on a later day.
     */
    suspend fun setReminder(id: String, reminder: Reminder?): AppResult<Unit>

    /** The reminder the phone suggests for the document is not wanted. */
    suspend fun dismissSuggestedReminder(id: String): AppResult<Unit>

    /**
     * Moves the document to the trash, on every device. Nothing is lost: [restore] brings it
     * back until the trash is emptied, [TRASH_RETENTION_DAYS] later.
     */
    suspend fun moveToTrash(id: String): AppResult<Unit>

    suspend fun restore(id: String): AppResult<Unit>

    /** Deletes the document for good: from this phone now, from the account as soon as it is reachable. */
    suspend fun delete(id: String): AppResult<Unit>

    /** Queues a document whose upload was rejected for another attempt. */
    suspend fun retryUpload(id: String): AppResult<Unit>

    /** Synchronises with the server now (push, then pull) and waits for the result. */
    suspend fun refresh(): AppResult<Unit>

    /** Decrypts one page image into memory (JPEG bytes). */
    suspend fun loadPageImage(pageId: String): AppResult<ByteArray>

    /**
     * Decrypts the first page of a document scanned on this phone (JPEG bytes),
     * for a preview in the library. Fails with [AppError.NotFound] for documents
     * that have no page images here.
     */
    suspend fun loadCoverImage(documentId: String): AppResult<ByteArray>

    /**
     * Hands the decrypted PDF to [block] as a stream. A document that only
     * exists on the server is downloaded first and kept, encrypted, for next time.
     */
    suspend fun <R> readPdf(id: String, block: suspend (InputStream) -> R): AppResult<R>

    /** Writes the decrypted PDF to [output], a destination the user chose. Nothing is left on disk here. */
    suspend fun exportTo(id: String, output: OutputStream): AppResult<Unit>

    /**
     * Writes the decrypted PDF to a temporary file in the app's private cache so
     * it can be shared with another app. The caller must call [deleteExport]
     * when the share is over.
     */
    suspend fun exportForSharing(id: String): AppResult<File>

    suspend fun deleteExport(file: File)

    /**
     * Removes temporary share files, unreferenced encrypted files left by an interrupted session,
     * and documents that were in the trash for too long and that no server knows about.
     */
    suspend fun cleanUpLeftovers()
}

internal class DocumentRepositoryImpl(
    private val dao: DocumentDao,
    private val files: EncryptedFileStore,
    private val documentFiles: DocumentFiles,
    private val exports: ExportFiles,
    private val remote: ScanovaRemote,
    private val syncScheduler: SyncScheduler,
    private val syncRunner: SyncRunner,
    private val dispatchers: AppDispatchers,
    private val clock: TimeSource,
    private val reminders: Reminders,
) : DocumentRepository {

    override fun observeDocuments(query: String): Flow<List<Document>> = observe(query, isPrivate = false)

    override fun observePrivateDocuments(query: String): Flow<List<Document>> = observe(query, isPrivate = true)

    private fun observe(query: String, isPrivate: Boolean): Flow<List<Document>> {
        val match = SearchQuery.toFtsMatch(query)
        val source = if (match == null) dao.observeVisible(isPrivate) else dao.observeSearch(match, isPrivate)
        return source.map { rows -> rows.map(DocumentEntity::toDomain) }
    }

    override suspend fun contents(): AppResult<List<DocumentContent>> = localIo {
        dao.observeVisible(isPrivate = false).first().map { DocumentContent(it.toDomain(), it.ocrText, it.contentSha256) }
    }

    override fun observePrivateIds(): Flow<Set<String>> =
        dao.observePrivateIds().map { it.toSet() }.distinctUntilChanged()

    override fun observeDocument(id: String): Flow<Document?> = dao.observeById(id).map { it?.toDomain() }

    override fun observePages(id: String): Flow<List<DocumentPage>> =
        dao.observePages(id).map { pages -> pages.map { it.toDomain() } }

    override fun observePendingSyncCount(): Flow<Int> = dao.observePendingCount()

    override suspend fun rename(id: String, title: String): AppResult<Unit> {
        val clean = title.trim().take(MAX_TITLE_LENGTH)
        if (clean.isEmpty()) return AppResult.Failure(AppError.Unexpected("blank_title"))
        return edit(id) { it.copy(title = clean) }
    }

    override suspend fun setTags(id: String, tags: List<String>): AppResult<Unit> {
        val clean = normalizeTags(tags).take(MAX_TAGS).map { it.take(MAX_TAG_LENGTH) }
        return edit(id) { it.copy(tags = encodeTags(clean)) }
    }

    override fun observeFolders(): Flow<List<String>> = dao.observeFolders().map { distinctFolders(it) }

    override fun observeTrash(): Flow<List<Document>> =
        dao.observeTrash(isPrivate = false).map { rows -> rows.map(DocumentEntity::toDomain) }

    override fun observePrivateTrash(): Flow<List<Document>> =
        dao.observeTrash(isPrivate = true).map { rows -> rows.map(DocumentEntity::toDomain) }

    override suspend fun setFolder(id: String, folder: String): AppResult<Unit> {
        val typed = cleanFolderName(folder)
        // Keep the spelling of a folder that exists already.
        val name = dao.observeFolders().first().firstOrNull { isSameFolder(it, typed) } ?: typed
        return edit(id) { it.copy(folder = name) }
    }

    override suspend fun setFavorite(id: String, favorite: Boolean): AppResult<Unit> =
        edit(id) { it.copy(favorite = favorite) }

    override suspend fun setPrivate(id: String, isPrivate: Boolean): AppResult<Unit> =
        edit(id) { it.copy(isPrivate = isPrivate) }

    override suspend fun setNote(id: String, note: String): AppResult<Unit> {
        val clean = note.replace("\r\n", "\n").trim().take(MAX_NOTE_LENGTH).trimEnd()
        return edit(id) { it.copy(note = clean) }
    }

    override suspend fun setReminder(id: String, reminder: Reminder?): AppResult<Unit> {
        val today = clock.now().atZone(ZoneId.systemDefault()).toLocalDate()
        return edit(id) { it.withReminder(reminder, toldOn = today) }
    }

    override suspend fun dismissSuggestedReminder(id: String): AppResult<Unit> {
        // Only this phone knows the suggestion: nothing to send.
        dao.modify(id) { it.copy(suggestedDate = null, suggestedKind = null) }
            ?: return AppResult.Failure(AppError.NotFound)
        return AppResult.Success(Unit)
    }

    override suspend fun moveToTrash(id: String): AppResult<Unit> =
        edit(id) { it.copy(trashedAt = it.trashedAt ?: clock.now().toEpochMilli()) }

    override suspend fun restore(id: String): AppResult<Unit> {
        val restored = edit(id) { it.copy(trashedAt = null) }
        // A document that never reached the account is waiting to be sent again.
        if (restored is AppResult.Success) syncScheduler.requestSync()
        return restored
    }

    private suspend fun edit(id: String, change: (DocumentEntity) -> DocumentEntity): AppResult<Unit> {
        var hadReminder = false
        val updated = dao.modify(id) { current ->
            hadReminder = current.reminderDate != null
            val changed = change(current)
            if (changed == current) {
                current
            } else {
                changed.copy(
                    updatedAt = clock.now().toEpochMilli(),
                    // Before the document exists on the server the create request carries the
                    // latest values. Afterwards the edit has to be sent as an update.
                    metadataDirty = current.metadataDirty || current.remoteCreated,
                )
            }
        } ?: return AppResult.Failure(AppError.NotFound)
        if (updated.metadataDirty) syncScheduler.requestSync()
        // Set, changed or settled, or its document went to the trash or came back.
        if (hadReminder || updated.reminderDate != null) reminders.refresh()
        return AppResult.Success(Unit)
    }

    override suspend fun delete(id: String): AppResult<Unit> {
        var deleteLocallyNow = false
        val updated = dao.modify(id) { current ->
            val next = SyncStateMachine.next(current.syncState.toDomain(), SyncEvent.DELETE_REQUESTED)
                ?: return@modify current
            // Never sent and not being sent: the server does not know it, nothing to confirm.
            deleteLocallyNow = !current.remoteCreated && current.syncState.toDomain() != UPLOADING
            current.copy(syncState = next.toLocal(), updatedAt = clock.now().toEpochMilli())
        } ?: return AppResult.Failure(AppError.NotFound)

        if (deleteLocallyNow) {
            documentFiles.deleteDocument(id)
        } else {
            // The content leaves the phone immediately; only the row waits for the server.
            documentFiles.deleteFilesOnly(updated.id)
            syncScheduler.requestSync()
        }
        if (updated.reminderDate != null) reminders.refresh()
        return AppResult.Success(Unit)
    }

    override suspend fun retryUpload(id: String): AppResult<Unit> {
        dao.modify(id) { current ->
            val next = SyncStateMachine.next(current.syncState.toDomain(), SyncEvent.RETRY_REQUESTED)
                ?: return@modify current
            current.copy(syncState = next.toLocal(), lastErrorCode = null, syncAttempts = 0)
        } ?: return AppResult.Failure(AppError.NotFound)
        syncScheduler.requestSync()
        return AppResult.Success(Unit)
    }

    override suspend fun refresh(): AppResult<Unit> {
        val report = try {
            // Restoring pages of documents from the server can take minutes; the background worker does it.
            syncRunner.run(restorePages = false)
        } catch (e: IOException) {
            return AppResult.Failure(AppError.LocalStorage)
        }
        return when (report.outcome) {
            SyncOutcome.COMPLETE -> {
                if (report.restorePending) syncScheduler.requestSync()
                AppResult.Success(Unit)
            }
            SyncOutcome.RETRY_LATER -> {
                // The background worker keeps trying with backoff.
                syncScheduler.requestSync()
                AppResult.Failure(report.error ?: AppError.NoConnection)
            }
            SyncOutcome.AUTH_REQUIRED -> AppResult.Failure(report.error ?: AppError.SignedOut)
        }
    }

    override suspend fun loadPageImage(pageId: String): AppResult<ByteArray> {
        // Edited and restored pages have a revision name; only a fresh scan's image is named after its page.
        val name = dao.getPage(pageId)?.imageFile ?: FileNames.page(pageId)
        return localIo { files.readBytes(name) }
    }

    override suspend fun loadCoverImage(documentId: String): AppResult<ByteArray> {
        val first = dao.getPages(documentId).firstOrNull() ?: return AppResult.Failure(AppError.NotFound)
        return localIo { files.readBytes(first.imageFile) }
    }

    override suspend fun <R> readPdf(id: String, block: suspend (InputStream) -> R): AppResult<R> {
        val name = when (val ensured = ensurePdfStored(id)) {
            is AppResult.Success -> ensured.value
            is AppResult.Failure -> return ensured
        }
        return localIo { files.openRead(name).use { input -> block(input) } }
    }

    override suspend fun exportTo(id: String, output: OutputStream): AppResult<Unit> =
        readPdf(id) { input -> output.use { input.copyTo(it) } }.asUnit()

    override suspend fun exportForSharing(id: String): AppResult<File> {
        val document = dao.getById(id) ?: return AppResult.Failure(AppError.NotFound)
        val target = withContext(dispatchers.io) { exports.newFile(exportFileName(document.title)) }
        val written = readPdf(id) { input -> target.outputStream().use { input.copyTo(it) } }
        return when (written) {
            is AppResult.Success -> AppResult.Success(target)
            is AppResult.Failure -> {
                withContext(dispatchers.io) { exports.delete(target) }
                written
            }
        }
    }

    override suspend fun deleteExport(file: File) = withContext(dispatchers.io) { exports.delete(file) }

    override suspend fun cleanUpLeftovers() {
        withContext(dispatchers.io) { exports.deleteAll() }
        try {
            // Never while a sync runs: a page restore stores files before the rows that use them.
            syncRunner.exclusive {
                val expired = clock.now().minus(TRASH_RETENTION_DAYS, ChronoUnit.DAYS).toEpochMilli()
                dao.getExpiredLocalTrash(expired).forEach { documentFiles.deleteDocument(it) }
                documentFiles.sweepOrphans()
            }
        } catch (e: IOException) {
            ScanovaLog.warn(TAG, "orphan_sweep_failed", e)
        }
    }

    /** Returns the file-store name of the document's PDF, downloading it first when needed. */
    private suspend fun ensurePdfStored(id: String): AppResult<String> {
        val document = dao.getById(id) ?: return AppResult.Failure(AppError.NotFound)
        document.pdfFile?.let { stored ->
            if (withContext(dispatchers.io) { files.exists(stored) }) return AppResult.Success(stored)
        }
        if (!document.fileUploaded) return AppResult.Failure(AppError.LocalStorage)

        val name = FileNames.pdf(id)
        // The searchable variant carries the server's OCR text layer; prefer it when it exists.
        val downloaded = remote.downloadFile(id, searchable = document.hasSearchablePdf) { input ->
            withContext(dispatchers.io) {
                files.write(name) { output -> input.copyTo(output) }
            }
        }
        return when (downloaded) {
            is AppResult.Failure -> downloaded
            is AppResult.Success -> {
                dao.modify(id) { it.copy(pdfFile = name) }
                AppResult.Success(name)
            }
        }
    }

    private suspend fun <R> localIo(block: suspend () -> R): AppResult<R> = withContext(dispatchers.io) {
        try {
            AppResult.Success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            ScanovaLog.warn(TAG, "local_read_failed", e)
            AppResult.Failure(AppError.LocalStorage)
        } catch (e: GeneralSecurityException) {
            ScanovaLog.warn(TAG, "local_decrypt_failed", e)
            AppResult.Failure(AppError.LocalStorage)
        }
    }

    private fun <T> AppResult<T>.asUnit(): AppResult<Unit> = when (this) {
        is AppResult.Success -> AppResult.Success(Unit)
        is AppResult.Failure -> this
    }

    private companion object {
        const val TAG = "Documents"
        val UPLOADING = app.scanova.core.data.model.SyncState.UPLOADING
    }
}

/** Limits of the server's API; the forms keep to them too. */
const val MAX_TITLE_LENGTH: Int = 200
const val MAX_TAGS: Int = 20
const val MAX_TAG_LENGTH: Int = 40
const val MAX_NOTE_LENGTH: Int = 2000

/** The file name to suggest when the user saves a copy of a document titled [title]. */
fun exportDisplayName(title: String): String = exportFileName(title)

/** A file name other apps can show: the title without characters that file systems reject. */
internal fun exportFileName(title: String): String {
    val cleaned = title
        .map { if (it.isLetterOrDigit() || it in " -_().") it else ' ' }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.')
        .take(MAX_EXPORT_NAME_LENGTH)
        .trim()
    return (cleaned.ifEmpty { "Scanova document" }) + ".pdf"
}

private const val MAX_EXPORT_NAME_LENGTH = 80
