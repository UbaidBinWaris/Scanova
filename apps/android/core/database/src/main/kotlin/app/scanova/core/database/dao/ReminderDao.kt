package app.scanova.core.database.dao

import androidx.room3.Dao
import androidx.room3.Query
import app.scanova.core.database.entity.DocumentEntity

/** Queries of the reminders this phone gives (`core:data` …/reminders). */
@Dao
interface ReminderDao {
    /** Documents of the library with a reminder, the earliest day first. What is in the trash stays silent. */
    @Query(
        """
        SELECT * FROM documents
        WHERE reminderDate IS NOT NULL AND syncState != 'PENDING_DELETE' AND trashedAt IS NULL
        ORDER BY reminderDate, id
        """,
    )
    suspend fun documentsWithReminder(): List<DocumentEntity>

    /** Notes that the phone reminded of the document on [day], unless its reminder is another one by now. */
    @Query(
        """
        UPDATE documents SET reminderNotifiedOn = :day
        WHERE id = :id AND reminderDate = :date AND reminderKind = :kind AND reminderDaysBefore = :daysBefore
        """,
    )
    suspend fun markReminded(id: String, date: String, kind: String, daysBefore: Int, day: String)
}
