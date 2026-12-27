package app.scanova.core.data.model

import app.scanova.core.common.result.AppError
import java.time.Instant
import java.time.LocalDate

/** Where a document stands between this phone and the server (docs/ARCHITECTURE.md §9). */
enum class SyncState {
    /** On this phone only; waiting to be uploaded. */
    LOCAL_ONLY,

    /** Being uploaded right now. */
    UPLOADING,

    /** The server has it. */
    SYNCED,

    /** Uploading failed in a way that waiting will not fix; see [Document.syncError]. */
    FAILED,

    /** Deleted on this phone; the server has not confirmed yet. Never shown in the library. */
    PENDING_DELETE,
}

/** What happens on the day of a [Reminder]. The names are the server's. */
enum class ReminderKind {
    /** Something has to be done or paid by then. */
    DUE,

    /** Something runs out: a card, a passport, a warranty. */
    EXPIRY,

    /** Anything else worth remembering. */
    OTHER,
    ;

    companion object {
        /** The kind called [name]; one a newer server may have added counts as [OTHER]. */
        fun of(name: String?): ReminderKind = entries.firstOrNull { it.name == name } ?: OTHER
    }
}

/** A day to remember about a document. */
data class Reminder(
    val date: LocalDate,
    val kind: ReminderKind,
    /** How many days earlier the phone already speaks up; 0 for on the day only. */
    val daysBefore: Int = 0,
)

data class Document(
    val id: String,
    val title: String,
    val tags: List<String>,
    val pageCount: Int,
    val sizeBytes: Long?,
    val capturedAt: Instant,
    val updatedAt: Instant,
    val syncState: SyncState,
    /** Something other than the pages was changed here and the change has not reached the server yet. */
    val hasUnsyncedChanges: Boolean,
    /** Why the last upload failed, when [syncState] is [SyncState.FAILED]. */
    val syncError: AppError?,
    /** The PDF is stored (encrypted) on this phone and can be opened without a connection. */
    val storedOnDevice: Boolean,
    /** The folder the document is filed in; empty for none. */
    val folder: String = "",
    val favorite: Boolean = false,
    /** When the document was moved to the trash; null while it is in the library. */
    val trashedAt: Instant? = null,
    /** What the user wrote about the document; empty for nothing. */
    val note: String = "",
    val reminder: Reminder? = null,
    /** A due or expiry date the phone read on the document and offers as a reminder. Never set with [reminder]. */
    val suggestedReminder: Reminder? = null,
    /** In the private folder: only shown there, after the phone's owner has unlocked it. */
    val isPrivate: Boolean = false,
)

/** A document with what is in it, for comparing it with others. */
class DocumentContent(
    val document: Document,
    /** The text recognised on its pages. */
    val text: String,
    /** The same for two documents whose files are the same to the last byte; null while unknown. */
    val fileHash: String?,
)

data class DocumentPage(
    val id: String,
    val position: Int,
    val width: Int,
    val height: Int,
)

data class User(
    val id: String,
    val email: String,
    val name: String,
    val mustChangePassword: Boolean,
    val storageUsedBytes: Long,
    val storageQuotaBytes: Long?,
    /** When the recovery code was made; null while there is none. */
    val recoveryCodeCreatedAt: Instant? = null,
)

/** A device signed in to the account. */
data class DeviceSession(
    val id: String,
    val deviceName: String,
    val model: String,
    val createdAt: Instant?,
    val lastUsedAt: Instant?,
    val isThisDevice: Boolean,
)

/** The server this phone is paired with, and what it said about itself. */
data class PairedServer(
    val url: String,
    /** True for the server built into the app (no custom server chosen). */
    val isDefault: Boolean = false,
    /** The server lets people create an account from the app. */
    val signup: Boolean = false,
    /** The server has recovery codes for forgotten passwords. */
    val recovery: Boolean = false,
    /** The server lets people delete their own account. */
    val accountDeletion: Boolean = false,
    /** The server has links and shared folders. */
    val sharing: Boolean = false,
    /** SHA-256 of the pinned CA certificate; null when the system trust store is used. */
    val caFingerprint: String?,
    val name: String?,
    val serverVersion: String?,
    val serverOcr: Boolean,
    val ai: Boolean,
)

/** What a pairing QR code contains. */
data class PairingCode(
    val serverUrl: String,
    val caFingerprint: String?,
)

sealed interface AuthState {
    data object SignedOut : AuthState

    /** Signed in with a temporary password: nothing works until it is changed. */
    data class PasswordChangeRequired(val user: User) : AuthState

    data class SignedIn(val user: User) : AuthState
}
