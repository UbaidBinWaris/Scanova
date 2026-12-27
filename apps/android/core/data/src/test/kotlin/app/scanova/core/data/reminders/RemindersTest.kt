package app.scanova.core.data.reminders

import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.documents.reminder
import app.scanova.core.data.documents.toDomain
import app.scanova.core.data.documents.withReminder
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.database.dao.ReminderDao
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.database.entity.LocalSyncState
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemindersTest {
    private val bill = Reminder(LocalDate.of(2026, 12, 20), ReminderKind.DUE, daysBefore = 3)
    private val dao = FakeReminderDao()
    private val notifier = FakeNotifier()
    private val alarm = FakeAlarm()
    private var now = Instant.parse("2026-12-17T09:00:00Z")
    private var appLocked = false
    private val reminders = Reminders(dao, notifier, alarm, TimeSource { now }, { appLocked }, zone = { ZoneOffset.UTC })

    @Test
    fun `it reminds once, remembers that, and sets the next wake-up`() = runTest {
        dao.add(document("a").withReminder(bill), document("b"))

        reminders.refresh()
        reminders.refresh()

        assertEquals(listOf("a"), notifier.shown)
        assertEquals("2026-12-17", dao.rows.getValue("a").reminderNotifiedOn)
        assertEquals(Duration.ofDays(3), alarm.wakesIn)
    }

    @Test
    fun `a reminder that is done, or whose document is gone, is taken back`() = runTest {
        dao.add(document("a").withReminder(bill), document("b").withReminder(bill))
        reminders.refresh()
        assertEquals(setOf("a", "b"), notifier.visible)

        dao.rows["a"] = dao.rows.getValue("a").withReminder(null)
        reminders.refresh()
        assertEquals(setOf("b"), notifier.visible)

        dao.rows.clear()
        reminders.refresh()
        assertTrue(notifier.visible.isEmpty())
        assertNull(alarm.wakesIn)
    }

    @Test
    fun `a reminder moved to a day far away takes its notification with it`() = runTest {
        dao.add(document("a").withReminder(bill))
        reminders.refresh()
        assertEquals(setOf("a"), notifier.visible)

        dao.rows["a"] = dao.rows.getValue("a").withReminder(bill.copy(date = LocalDate.of(2027, 3, 1)))
        reminders.refresh()
        assertTrue(notifier.visible.isEmpty())
    }

    @Test
    fun `reminders missed for want of permission come once it is given`() = runTest {
        dao.add(document("a").withReminder(bill))
        notifier.allowed = false
        reminders.refresh()
        assertTrue(notifier.shown.isEmpty())
        assertNull(dao.rows.getValue("a").reminderNotifiedOn)

        notifier.allowed = true
        now = Instant.parse("2026-12-18T12:00:00Z")
        reminders.refresh()
        assertEquals(listOf("a"), notifier.shown)
    }

    @Test
    fun `with the app lock on, a reminder does not name the document`() = runTest {
        dao.add(document("a").withReminder(bill))
        reminders.refresh()
        assertTrue(notifier.discreet.isEmpty())

        appLocked = true
        dao.add(document("b").withReminder(bill))
        reminders.refresh()
        assertEquals(listOf("a", "b"), notifier.shown)
        assertEquals(setOf("b"), notifier.discreet)
    }

    @Test
    fun `a private document is never named, also when it was before`() = runTest {
        dao.add(document("a").withReminder(bill), document("b").copy(isPrivate = true).withReminder(bill))
        reminders.refresh()
        assertEquals(setOf("a", "b"), notifier.visible)
        assertEquals(setOf("b"), notifier.discreet)

        dao.rows["a"] = dao.rows.getValue("a").copy(isPrivate = true)
        reminders.refresh()
        // Whoever made it private has just seen it; the one that never named its document may stay.
        assertEquals(setOf("b"), notifier.visible)
    }

    @Test
    fun `the last wake-up does not cancel itself`() = runTest {
        reminders.refresh(fromAlarm = true)
        assertEquals(0, alarm.cancelled)
        reminders.refresh()
        assertEquals(1, alarm.cancelled)
    }

    @Test
    fun `setting a reminder answers the phone's offer and starts afresh`() {
        val offered = document("a").copy(suggestedDate = "2026-12-20", suggestedKind = "DUE")
        assertEquals(bill, offered.toDomain().suggestedReminder)

        val set = offered.withReminder(bill, toldOn = LocalDate.of(2026, 12, 17))
        assertEquals(bill, set.reminder())
        assertEquals("2026-12-17", set.reminderNotifiedOn)
        assertNull(set.toDomain().suggestedReminder)

        // The same reminder again, as every sync brings it, does not remind a second time.
        assertEquals(set, set.withReminder(bill))
        // Another day does.
        assertNull(set.withReminder(bill.copy(date = LocalDate.of(2027, 1, 20))).reminderNotifiedOn)
        // Removed, and nothing left of it.
        val done = set.withReminder(null, toldOn = LocalDate.of(2026, 12, 18))
        assertEquals(document("a"), done)
    }

    private fun document(id: String) = DocumentEntity(
        id = id,
        title = "Title $id",
        tags = "",
        pageCount = 1,
        sizeBytes = null,
        contentSha256 = null,
        capturedAt = 0,
        createdAt = 0,
        updatedAt = 0,
        ocrText = "",
        pdfFile = null,
        syncState = LocalSyncState.SYNCED,
        remoteCreated = true,
        fileUploaded = true,
        metadataDirty = false,
        ocrStatus = "NONE",
        hasSearchablePdf = false,
        lastErrorCode = null,
        syncAttempts = 0,
    )

    private class FakeReminderDao : ReminderDao {
        val rows = LinkedHashMap<String, DocumentEntity>()

        fun add(vararg documents: DocumentEntity) = documents.forEach { rows[it.id] = it }

        override suspend fun documentsWithReminder() = rows.values.filter { it.reminderDate != null }

        override suspend fun markReminded(id: String, date: String, kind: String, daysBefore: Int, day: String) {
            val row = rows[id] ?: return
            if (row.reminderDate == date && row.reminderKind == kind && row.reminderDaysBefore == daysBefore) {
                rows[id] = row.copy(reminderNotifiedOn = day)
            }
        }
    }

    private class FakeNotifier : ReminderNotifier {
        var allowed = true
        val shown = mutableListOf<String>()
        val visible = mutableSetOf<String>()
        val discreet = mutableSetOf<String>()

        override fun canNotify() = allowed

        override fun show(document: Document, discreet: Boolean) {
            shown += document.id
            visible += document.id
            if (discreet) this.discreet += document.id
        }

        override fun withdrawExcept(documentIds: Set<String>) {
            visible.retainAll(documentIds)
        }

        override fun withdrawNamed(documentIds: Set<String>) {
            visible.removeAll { it in documentIds && it !in discreet }
        }
    }

    private class FakeAlarm : ReminderAlarm {
        var wakesIn: Duration? = null
        var cancelled = 0

        override fun wakeIn(delay: Duration, fromAlarm: Boolean) {
            wakesIn = delay
        }

        override fun cancel() {
            wakesIn = null
            cancelled++
        }
    }
}
