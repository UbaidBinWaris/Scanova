package app.scanova.core.database.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.database.entity.PageEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class DocumentDao {

    // ── Reads for the UI ────────────────────────────────────────────────

    // Lists hold either the private documents or the others, never both: whoever asks has to say which.

    @Query(
        """
        SELECT * FROM documents
        WHERE isPrivate = :isPrivate AND syncState != 'PENDING_DELETE' AND trashedAt IS NULL
        ORDER BY capturedAt DESC, id
        """,
    )
    abstract fun observeVisible(isPrivate: Boolean): Flow<List<DocumentEntity>>

    /** What is in the trash, most recently trashed first. */
    @Query(
        """
        SELECT * FROM documents
        WHERE isPrivate = :isPrivate AND syncState != 'PENDING_DELETE' AND trashedAt IS NOT NULL
        ORDER BY trashedAt DESC, id
        """,
    )
    abstract fun observeTrash(isPrivate: Boolean): Flow<List<DocumentEntity>>

    /** The folder names in use, as they were typed. One that only private documents are in stays unnamed. */
    @Query(
        """
        SELECT DISTINCT folder FROM documents
        WHERE folder != '' AND isPrivate = 0 AND syncState != 'PENDING_DELETE' AND trashedAt IS NULL
        """,
    )
    abstract fun observeFolders(): Flow<List<String>>

    /** Which documents are private, wherever they are. */
    @Query("SELECT id FROM documents WHERE isPrivate = 1")
    abstract fun observePrivateIds(): Flow<List<String>>

    /**
     * Full-text search. [match] must be an FTS expression built from user
     * input by the data layer, never raw user text.
     */
    @Query(
        """
        SELECT d.* FROM documents AS d
        JOIN documents_fts AS f ON f.docid = d.rowid
        WHERE documents_fts MATCH :match AND d.isPrivate = :isPrivate
          AND d.syncState != 'PENDING_DELETE' AND d.trashedAt IS NULL
        ORDER BY d.capturedAt DESC, d.id
        """,
    )
    abstract fun observeSearch(match: String, isPrivate: Boolean): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id AND syncState != 'PENDING_DELETE' AND trashedAt IS NULL")
    abstract fun observeById(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    abstract fun observePages(documentId: String): Flow<List<PageEntity>>

    // ── Reads for sync ──────────────────────────────────────────────────

    @Query("SELECT * FROM documents WHERE id = :id")
    abstract suspend fun getById(id: String): DocumentEntity?

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    abstract suspend fun getPages(documentId: String): List<PageEntity>

    /**
     * Documents with something to send: not yet uploaded, failed earlier, or edited since.
     * One that went to the trash before the server ever saw it is not worth uploading.
     */
    @Query(
        """
        SELECT * FROM documents
        WHERE (syncState IN ('LOCAL_ONLY', 'UPLOADING', 'FAILED') AND (trashedAt IS NULL OR remoteCreated = 1))
           OR (syncState = 'SYNCED' AND metadataDirty = 1)
        ORDER BY createdAt
        """,
    )
    abstract suspend fun getPendingPush(): List<DocumentEntity>

    /**
     * Sends note and reminder of every synced document once more: a server from before
     * them accepted the change and dropped both. Returns how many documents that is.
     */
    @Query(
        """
        UPDATE documents SET metadataDirty = 1
        WHERE syncState = 'SYNCED' AND metadataDirty = 0 AND (note != '' OR reminderDate IS NOT NULL)
        """,
    )
    abstract suspend fun markNotesUnsent(): Int

    /** The same for which documents are private: a server from before the private folder dropped that. */
    @Query("UPDATE documents SET metadataDirty = 1 WHERE syncState = 'SYNCED' AND metadataDirty = 0 AND isPrivate = 1")
    abstract suspend fun markPrivacyUnsent(): Int

    /** What the server has of the library, private documents included. */
    @Query(
        """
        SELECT * FROM documents
        WHERE remoteCreated = 1 AND syncState != 'PENDING_DELETE' AND trashedAt IS NULL
        ORDER BY capturedAt DESC, id
        """,
    )
    abstract suspend fun getOnServer(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE syncState = 'PENDING_DELETE'")
    abstract suspend fun getPendingDelete(): List<DocumentEntity>

    @Query(
        """
        SELECT COUNT(*) FROM documents
        WHERE (syncState IN ('LOCAL_ONLY', 'UPLOADING', 'FAILED') AND (trashedAt IS NULL OR remoteCreated = 1))
           OR syncState = 'PENDING_DELETE'
           OR (syncState = 'SYNCED' AND metadataDirty = 1)
        """,
    )
    abstract fun observePendingCount(): Flow<Int>

    /**
     * Documents only this phone knows that went to the trash before [before]. The server
     * empties the trash of an account; nobody else does it for these.
     */
    @Query("SELECT id FROM documents WHERE trashedAt < :before AND remoteCreated = 0")
    abstract suspend fun getExpiredLocalTrash(before: Long): List<String>

    /** Every document there is, also in the trash and waiting to be deleted. */
    @Query("SELECT id FROM documents")
    abstract suspend fun getAllIds(): List<String>

    // ── Writes ──────────────────────────────────────────────────────────

    @Insert
    abstract suspend fun insert(document: DocumentEntity)

    @Insert
    abstract suspend fun insertPages(pages: List<PageEntity>)

    @Update
    abstract suspend fun update(document: DocumentEntity)

    /** Pages go with the document (foreign key, ON DELETE CASCADE). */
    @Query("DELETE FROM documents WHERE id = :id")
    abstract suspend fun deleteById(id: String)

    @Query("DELETE FROM documents")
    abstract suspend fun deleteAll()

    @Transaction
    open suspend fun insertWithPages(document: DocumentEntity, pages: List<PageEntity>) {
        insert(document)
        insertPages(pages)
    }

    /**
     * Puts what [copy] makes of a document and its pages in their place, in one transaction.
     * The copy has ids of its own. Returns false when the document does not exist (any more).
     */
    @Transaction
    open suspend fun replaceWithCopy(
        id: String,
        copy: (DocumentEntity, List<PageEntity>) -> Pair<DocumentEntity, List<PageEntity>>,
    ): Boolean {
        val current = getById(id) ?: return false
        val (document, pages) = copy(current, getPages(id))
        insertWithPages(document, pages)
        deleteById(id)
        return true
    }

    /**
     * Read-modify-write in one transaction, so a sync result and a user edit
     * that land at the same moment cannot overwrite each other. Returns the
     * stored row, or null when the document does not exist.
     */
    @Transaction
    open suspend fun modify(id: String, change: (DocumentEntity) -> DocumentEntity): DocumentEntity? {
        val current = getById(id) ?: return null
        val updated = change(current)
        if (updated != current) update(updated)
        return updated
    }

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    abstract suspend fun deletePages(documentId: String)

    @Update
    abstract suspend fun updatePage(page: PageEntity)

    @Query("SELECT * FROM pages WHERE id = :pageId")
    abstract suspend fun getPage(pageId: String): PageEntity?

    /**
     * Replaces a document's page list and its row in one transaction: an edit
     * either lands completely or not at all. Returns the stored document row, or
     * null when the document no longer exists (nothing is written then).
     */
    @Transaction
    open suspend fun replacePages(
        documentId: String,
        pages: List<PageEntity>,
        change: (DocumentEntity) -> DocumentEntity,
    ): DocumentEntity? {
        val current = getById(documentId) ?: return null
        val updated = change(current)
        deletePages(documentId)
        insertPages(pages)
        if (updated != current) update(updated)
        return updated
    }

    // ── Pages: backup to and restore from the server ────────────────────

    /** Synced documents whose page list changed here and still has to be sent. */
    @Query("SELECT * FROM documents WHERE syncState = 'SYNCED' AND pagesDirty = 1 ORDER BY createdAt")
    abstract suspend fun getPagesToPush(): List<DocumentEntity>

    /**
     * Synced documents whose pages here are missing or out of date, most recently changed first.
     * The trash waits: its pages are only needed once a document comes back.
     */
    @Query(
        """
        SELECT * FROM documents
        WHERE syncState = 'SYNCED' AND pagesStale = 1 AND pagesDirty = 0 AND trashedAt IS NULL
        ORDER BY updatedAt DESC
        """,
    )
    abstract suspend fun getPagesToRestore(): List<DocumentEntity>

    /** Queues every synced document that has no page on this phone for a page restore. */
    @Query(
        """
        UPDATE documents SET pagesStale = 1
        WHERE syncState = 'SYNCED' AND fileUploaded = 1 AND pagesDirty = 0 AND pagesStale = 0
          AND NOT EXISTS (SELECT 1 FROM pages WHERE pages.documentId = documents.id)
        """,
    )
    abstract suspend fun markPagelessDocumentsStale(): Int

    /** Pages whose original is stored on the server but not (yet) on this phone. */
    @Query(
        """
        SELECT p.* FROM pages AS p JOIN documents AS d ON d.id = p.documentId
        WHERE d.syncState = 'SYNCED' AND d.pagesDirty = 0 AND d.pagesStale = 0 AND d.trashedAt IS NULL
          AND p.originalFile IS NULL AND p.originalUploaded = 1 AND p.originalSha256 IS NOT NULL
        ORDER BY d.updatedAt DESC, p.position
        """,
    )
    abstract suspend fun getMissingOriginals(): List<PageEntity>

    /** How many of [pageIds] belong to a document other than [documentId]. */
    @Query("SELECT COUNT(*) FROM pages WHERE id IN (:pageIds) AND documentId != :documentId")
    abstract suspend fun countPagesElsewhere(documentId: String, pageIds: List<String>): Int

    /** Read-modify-write of one page in a transaction. Returns the stored row, or null when the page is gone. */
    @Transaction
    open suspend fun modifyPage(pageId: String, change: (PageEntity) -> PageEntity): PageEntity? {
        val current = getPage(pageId) ?: return null
        val updated = change(current)
        if (updated != current) updatePage(updated)
        return updated
    }

    /**
     * Replaces a document's pages with restored ones in one transaction, if
     * [change] accepts the document as it is now (it returns null to refuse:
     * nothing is written then). Returns the pages that were replaced, or null.
     */
    @Transaction
    open suspend fun restorePages(
        documentId: String,
        pages: List<PageEntity>,
        change: (DocumentEntity) -> DocumentEntity?,
    ): List<PageEntity>? {
        val current = getById(documentId) ?: return null
        val updated = change(current) ?: return null
        val previous = getPages(documentId)
        deletePages(documentId)
        insertPages(pages)
        if (updated != current) update(updated)
        return previous
    }

    // ── File bookkeeping ────────────────────────────────────────────────

    @Query("SELECT imageFile FROM pages")
    abstract suspend fun getAllPageFiles(): List<String>

    @Query("SELECT originalFile FROM pages WHERE originalFile IS NOT NULL")
    abstract suspend fun getAllOriginalFiles(): List<String>

    @Query("SELECT pdfFile FROM documents WHERE pdfFile IS NOT NULL")
    abstract suspend fun getAllPdfFiles(): List<String>
}
