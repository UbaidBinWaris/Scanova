package app.scanova.core.database.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * One scanned document. [id] is the UUID generated on the phone, which is also
 * the document's public id on the server, so uploads are idempotent.
 *
 * All times are epoch milliseconds (UTC).
 */
@Entity(
    tableName = "documents",
    indices = [
        Index("syncState"),
        Index("capturedAt"),
    ],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** Tags joined with a line feed. A tag never contains a line feed. */
    val tags: String,
    val pageCount: Int,
    /** Size of the PDF in bytes, when known. */
    val sizeBytes: Long?,
    /** SHA-256 of the PDF as lower-case hex, when known. */
    val contentSha256: String?,
    val capturedAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    /** Text recognised on the phone, all pages. Feeds local search and `clientOcrText`. */
    val ocrText: String,
    /** Name of the encrypted PDF in the file store; null while it only exists on the server. */
    val pdfFile: String?,
    val syncState: LocalSyncState,
    /** `POST /documents` has succeeded at least once. */
    val remoteCreated: Boolean,
    /** `PUT /documents/:id/file` has succeeded. */
    val fileUploaded: Boolean,
    /** Something of the document other than its pages was changed here after the last successful push. */
    val metadataDirty: Boolean,
    /** Server-side OCR status (`NONE`, `PENDING`, `DONE`, `FAILED`). */
    val ocrStatus: String,
    val hasSearchablePdf: Boolean,
    /** Error code of the last failed sync attempt; never a message. */
    val lastErrorCode: String?,
    val syncAttempts: Int,
    /**
     * The page list (order, edit recipes, originals) changed here after the last
     * time it was sent to the server. Set by every page edit; cleared by sync.
     */
    @ColumnInfo(defaultValue = "0")
    val pagesDirty: Boolean = false,
    /**
     * The pages here are missing or older than the server's (a document restored
     * from the account, or changed on another device). Sync rebuilds them from
     * the server's PDF and page list, then clears this.
     */
    @ColumnInfo(defaultValue = "0")
    val pagesStale: Boolean = false,
    /**
     * The server's `pagesUpdatedAt` (ISO-8601, as the server wrote it) that the
     * pages here match; null when unknown. A different value on the server means
     * the pages changed elsewhere.
     */
    @ColumnInfo(defaultValue = "NULL")
    val remotePagesUpdatedAt: String? = null,
    /**
     * Version of the on-device rules (document type and title, `core:ml`)
     * that last looked at this document's text; 0 = not yet. Kept so a
     * document is analysed once, and a type tag the user removed is not
     * added again.
     */
    @ColumnInfo(defaultValue = "0")
    val analysisVersion: Int = 0,
    /** The folder the document is filed in; empty for none. A folder exists while a document is in it. */
    @ColumnInfo(defaultValue = "")
    val folder: String = "",
    @ColumnInfo(defaultValue = "0")
    val favorite: Boolean = false,
    /** When the document was moved to the trash; null while it is in the library. */
    @ColumnInfo(defaultValue = "NULL")
    val trashedAt: Long? = null,
    /** What the user wrote about the document; empty for nothing. */
    @ColumnInfo(defaultValue = "")
    val note: String = "",
    /** The day a reminder is about (`yyyy-MM-dd`); null while the document has none. */
    @ColumnInfo(defaultValue = "NULL")
    val reminderDate: String? = null,
    /** What happens on that day: the server's name for it (`DUE`, `EXPIRY`, `OTHER`). */
    @ColumnInfo(defaultValue = "NULL")
    val reminderKind: String? = null,
    /** How many days earlier the phone already speaks up; 0 for on the day only. */
    @ColumnInfo(defaultValue = "0")
    val reminderDaysBefore: Int = 0,
    /**
     * The last day (`yyyy-MM-dd`) this phone reminded, or the day the reminder was set here.
     * Only this phone's business: every phone of an account reminds on its own.
     */
    @ColumnInfo(defaultValue = "NULL")
    val reminderNotifiedOn: String? = null,
    /** A due or expiry date the phone read in the text and offers as a reminder; null when there is none. */
    @ColumnInfo(defaultValue = "NULL")
    val suggestedDate: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val suggestedKind: String? = null,
    /** In the private folder: no list, search or count shows the document without asking for it by name. */
    @ColumnInfo(defaultValue = "0")
    val isPrivate: Boolean = false,
)
