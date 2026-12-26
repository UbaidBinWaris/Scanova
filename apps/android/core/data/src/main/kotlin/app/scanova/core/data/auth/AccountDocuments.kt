package app.scanova.core.data.auth

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.util.Sha256CountingOutputStream
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.reminders.Reminders
import app.scanova.core.data.storage.DocumentFiles
import app.scanova.core.data.storage.LocalDataCleaner
import app.scanova.core.data.storage.StoredOriginal
import app.scanova.core.data.storage.describe
import app.scanova.core.data.sync.SyncRunner
import app.scanova.core.database.dao.DocumentDao
import app.scanova.core.database.dao.SyncMetaDao
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.database.entity.LocalSyncState
import app.scanova.core.database.entity.PageEntity
import app.scanova.core.security.file.EncryptedFileStore
import java.io.IOException
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The documents on this phone, when their account is deleted. */
internal interface AccountDocuments {
    /**
     * Fetches whatever is only on the server, makes sure that every document can be opened on this
     * phone, and then runs [deleteAccount]. No sync gets in between. When something is missing
     * [deleteAccount] does not run. Until it runs all of this can be cancelled, from then on not.
     */
    suspend fun whenAllHere(
        onProgress: (DeletionProgress) -> Unit,
        deleteAccount: suspend () -> AppResult<Unit>,
    ): DeletionResult

    /**
     * Makes the documents this phone's own, as if they had been scanned without an account. What
     * has no file here goes: documents waiting to be deleted, and in the trash. Can be repeated.
     */
    suspend fun detach()

    /** Removes the documents, and everything else of the account. */
    suspend fun erase()
}

internal class LocalAccountDocuments(
    private val dao: DocumentDao,
    private val metaDao: SyncMetaDao,
    private val files: EncryptedFileStore,
    private val documentFiles: DocumentFiles,
    private val documents: DocumentRepository,
    private val syncRunner: SyncRunner,
    private val cleaner: LocalDataCleaner,
    private val reminders: Reminders,
    private val dispatchers: AppDispatchers,
) : AccountDocuments {

    /** What [readAll] found, by file name, so that [detach] need not read every file again. */
    private val checked = ConcurrentHashMap<String, StoredOriginal>()

    override suspend fun whenAllHere(
        onProgress: (DeletionProgress) -> Unit,
        deleteAccount: suspend () -> AppResult<Unit>,
    ): DeletionResult = syncRunner.fetchEverything(onLeft = { onProgress(DeletionProgress.Fetching(it)) }) { stoppedBy ->
        if (stoppedBy != null) return@fetchEverything DeletionResult.Failed(stoppedBy)
        readAll(onProgress)?.let { return@fetchEverything it }
        withContext(NonCancellable) {
            onProgress(DeletionProgress.Deleting)
            when (val answer = deleteAccount()) {
                is AppResult.Success -> DeletionResult.Deleted
                is AppResult.Failure -> DeletionResult.Failed(answer.error)
            }
        }
    }

    /**
     * Reads the PDF of every document the server has from start to end; one that is only there is
     * downloaded by that. Reading proves that it can be decrypted. Returns the first that failed.
     */
    private suspend fun readAll(onProgress: (DeletionProgress) -> Unit): DeletionResult.Failed? {
        checked.clear()
        val onServer = dao.observeVisible().first().filter { it.remoteCreated }
        onServer.forEachIndexed { index, document ->
            currentCoroutineContext().ensureActive()
            onProgress(DeletionProgress.Checking(onServer.size - index))
            val read = documents.readPdf(document.id) { input ->
                val counting = Sha256CountingOutputStream(Nowhere)
                input.copyTo(counting)
                counting.sha256Hex() to counting.byteCount
            }
            when (read) {
                is AppResult.Success -> dao.getById(document.id)?.pdfFile?.let { file ->
                    val (sha256, size) = read.value
                    checked[file] = StoredOriginal(file, sha256, size)
                }
                // Deleted meanwhile, which is fine.
                is AppResult.Failure ->
                    if (read.error != AppError.NotFound) return DeletionResult.Failed(read.error, document.title)
            }
        }
        return null
    }

    override suspend fun detach() = syncRunner.exclusive {
        for (id in dao.getAllIds()) {
            val document = dao.getById(id) ?: continue
            val file = document.pdfFile?.takeIf { withContext(dispatchers.io) { files.exists(it) } }
            if (file == null || document.syncState == LocalSyncState.PENDING_DELETE) {
                documentFiles.deleteDocument(id)
                continue
            }
            // A file that came from the server can be another one than was uploaded (with the text layer).
            val pdf = checked[file] ?: if (document.fileUploaded) describeOrNull(file) else null
            dao.replaceWithCopy(id) { current, pages ->
                val copy = current.detached(newId(), pdf.takeIf { current.pdfFile == file })
                copy to pages.map { it.detached(newId(), copy.id) }
            }
        }
        metaDao.deleteAll()
        checked.clear()
        // The notifications name documents by the ids they had.
        reminders.refresh()
    }

    override suspend fun erase() {
        checked.clear()
        cleaner.wipeAccountData()
    }

    private suspend fun describeOrNull(file: String): StoredOriginal? = withContext(dispatchers.io) {
        try {
            files.describe(file)
        } catch (e: IOException) {
            ScanovaLog.warn(TAG, "describe_failed", e)
            null
        } catch (e: GeneralSecurityException) {
            ScanovaLog.warn(TAG, "describe_failed", e)
            null
        }
    }

    private fun newId(): String = UUID.randomUUID().toString()

    /** Where bytes go that are only read to be hashed (`OutputStream.nullOutputStream()` needs API 33). */
    private object Nowhere : OutputStream() {
        override fun write(b: Int) = Unit

        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private companion object {
        const val TAG = "AccountDocuments"
    }
}

/**
 * The document as this phone's own. It gets another [id]: the server still holds the old one
 * until it has cleaned up after the account, and would refuse it from the next one.
 *
 * @param pdf the stored PDF as it really is, when the row may not say so
 */
internal fun DocumentEntity.detached(id: String, pdf: StoredOriginal?): DocumentEntity = copy(
    id = id,
    sizeBytes = pdf?.sizeBytes ?: sizeBytes,
    contentSha256 = pdf?.sha256 ?: contentSha256,
    syncState = LocalSyncState.LOCAL_ONLY,
    remoteCreated = false,
    fileUploaded = false,
    metadataDirty = false,
    ocrStatus = "NONE",
    hasSearchablePdf = false,
    lastErrorCode = null,
    syncAttempts = 0,
    pagesDirty = true,
    pagesStale = false,
    remotePagesUpdatedAt = null,
)

/** The page in the detached document [documentId]. An original that only the server had is gone. */
internal fun PageEntity.detached(id: String, documentId: String): PageEntity = copy(
    id = id,
    documentId = documentId,
    originalSha256 = originalSha256.takeIf { originalFile != null },
    originalSizeBytes = originalSizeBytes.takeIf { originalFile != null },
    originalUploaded = false,
)
