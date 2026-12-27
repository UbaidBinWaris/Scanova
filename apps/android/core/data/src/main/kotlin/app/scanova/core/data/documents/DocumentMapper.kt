package app.scanova.core.data.documents

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.DocumentPage
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.model.SyncState
import app.scanova.core.data.reminders.usualDaysBefore
import app.scanova.core.data.sync.SyncErrorCodec
import app.scanova.core.data.util.parseDayOrNull
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.database.entity.LocalSyncState
import app.scanova.core.database.entity.PageEntity
import java.time.Instant
import java.time.LocalDate

private const val TAG_SEPARATOR = "\n"

internal fun encodeTags(tags: List<String>): String = tags.joinToString(TAG_SEPARATOR)

internal fun decodeTags(stored: String): List<String> =
    if (stored.isEmpty()) emptyList() else stored.split(TAG_SEPARATOR)

internal fun LocalSyncState.toDomain(): SyncState = SyncState.valueOf(name)

internal fun SyncState.toLocal(): LocalSyncState = LocalSyncState.valueOf(name)

internal fun DocumentEntity.toDomain(): Document = Document(
    id = id,
    title = title,
    tags = decodeTags(tags),
    pageCount = pageCount,
    sizeBytes = sizeBytes,
    capturedAt = Instant.ofEpochMilli(capturedAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
    syncState = syncState.toDomain(),
    hasUnsyncedChanges = metadataDirty,
    syncError = if (syncState == LocalSyncState.FAILED) SyncErrorCodec.decode(lastErrorCode) else null,
    storedOnDevice = pdfFile != null,
    folder = folder,
    favorite = favorite,
    trashedAt = trashedAt?.let(Instant::ofEpochMilli),
    note = note,
    reminder = reminder(),
    suggestedReminder = suggestedReminder(),
    isPrivate = isPrivate,
)

internal fun DocumentEntity.reminder(): Reminder? {
    val date = parseDayOrNull(reminderDate) ?: return null
    return Reminder(date, ReminderKind.of(reminderKind), reminderDaysBefore)
}

/** What the phone suggests, with the usual early warning; nothing once the document has a reminder. */
private fun DocumentEntity.suggestedReminder(): Reminder? {
    if (reminderDate != null) return null
    val date = parseDayOrNull(suggestedDate) ?: return null
    return ReminderKind.of(suggestedKind).let { kind -> Reminder(date, kind, usualDaysBefore(kind)) }
}

/**
 * The document with [reminder] (null for none). A reminder that did not change keeps what this
 * phone already told; a new one is told from the start, unless [toldOn] says up to which day it
 * counts as told. Any reminder answers the phone's own suggestion.
 */
internal fun DocumentEntity.withReminder(reminder: Reminder?, toldOn: LocalDate? = null): DocumentEntity {
    if (reminder == reminder()) return this
    return copy(
        reminderDate = reminder?.date?.toString(),
        reminderKind = reminder?.kind?.name,
        reminderDaysBefore = reminder?.daysBefore ?: 0,
        reminderNotifiedOn = toldOn?.toString().takeIf { reminder != null },
        suggestedDate = suggestedDate.takeIf { reminder == null },
        suggestedKind = suggestedKind.takeIf { reminder == null },
    )
}

internal fun PageEntity.toDomain(): DocumentPage = DocumentPage(
    id = id,
    position = position,
    width = width,
    height = height,
)
