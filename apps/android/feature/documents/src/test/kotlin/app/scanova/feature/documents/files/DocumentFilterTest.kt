package app.scanova.feature.documents.files

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.model.SyncState
import app.scanova.core.ml.insight.DocumentType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFilterTest {
    private val today = LocalDate.of(2026, 12, 26)

    private val bill = document("bill", captured = "2026-12-20T10:00:00Z", tags = listOf("Bill", "home"))
    private val lease = document("lease", captured = "2026-11-27T10:00:00Z", tags = listOf("Home"))
    private val ticket = document("ticket", captured = "2025-06-01T10:00:00Z", tags = listOf("ticket", "Trip"))
    private val library = listOf(bill, lease, ticket)

    private fun filtered(filter: DocumentFilter, zone: ZoneId = ZoneOffset.UTC) =
        filterDocuments(library, filter, today, zone).map { it.id }

    @Test
    fun `no filter lets everything through`() {
        assertFalse(DocumentFilter().isActive)
        assertEquals(listOf("bill", "lease", "ticket"), filtered(DocumentFilter()))
    }

    @Test
    fun `a type and a tag are found however they are written`() {
        assertEquals(listOf("bill"), filtered(DocumentFilter(tag = "Bill")))
        assertEquals(listOf("bill", "lease"), filtered(DocumentFilter(tag = " HOME ")))
        assertEquals(listOf("ticket"), filtered(DocumentFilter(tag = DocumentType.TICKET.tag)))
        assertEquals(emptyList<String>(), filtered(DocumentFilter(tag = "ho")))
    }

    @Test
    fun `scan times count whole days, today included`() {
        assertEquals(listOf("bill"), filtered(DocumentFilter(scanned = ScanPeriod.WEEK)))
        // The 30th day back is 27 November.
        assertEquals(listOf("bill", "lease"), filtered(DocumentFilter(scanned = ScanPeriod.MONTH)))
        assertEquals(listOf("bill", "lease"), filtered(DocumentFilter(scanned = ScanPeriod.THIS_YEAR)))
        assertEquals(listOf("ticket"), filtered(DocumentFilter(scanned = ScanPeriod.LAST_YEAR)))
        assertEquals(listOf("lease"), filtered(DocumentFilter(tag = "home", scanned = ScanPeriod.DATES, to = LocalDate.of(2026, 12, 1))))
    }

    @Test
    fun `chosen days include both ends, either may be open, and their order does not matter`() {
        val first = LocalDate.of(2026, 11, 27)
        val last = LocalDate.of(2026, 12, 20)
        val chosen = DocumentFilter(scanned = ScanPeriod.DATES, from = first, to = last)
        assertEquals(listOf("bill", "lease"), filtered(chosen))
        assertEquals(listOf("bill", "lease"), filtered(chosen.copy(from = last, to = first)))
        assertEquals(listOf("bill", "lease"), filtered(chosen.copy(to = null)))
        assertEquals(listOf("lease", "ticket"), filtered(chosen.copy(from = null, to = first)))
        assertEquals(listOf("bill", "lease", "ticket"), filtered(DocumentFilter(scanned = ScanPeriod.DATES)))
    }

    @Test
    fun `the day is the one where the user is`() {
        val late = document("late", captured = "2026-12-31T23:30:00Z")
        val newYear = DocumentFilter(scanned = ScanPeriod.DATES, from = LocalDate.of(2027, 1, 1))
        assertEquals(1, filterDocuments(listOf(late), newYear, today, ZoneId.of("Asia/Karachi")).size)
        assertEquals(0, filterDocuments(listOf(late), newYear, today, ZoneOffset.UTC).size)
    }

    @Test
    fun `another period forgets the chosen days`() {
        val chosen = DocumentFilter(tag = "home", scanned = ScanPeriod.DATES, from = today)
        assertEquals(DocumentFilter(tag = "home", scanned = ScanPeriod.WEEK), chosen.scanned(ScanPeriod.WEEK))
    }

    @Test
    fun `it survives being saved`() {
        listOf(
            DocumentFilter(),
            DocumentFilter(tag = "a,b: c"),
            DocumentFilter(tag = "Bill", scanned = ScanPeriod.DATES, from = today),
            DocumentFilter(scanned = ScanPeriod.DATES, from = today, to = today.plusDays(1)),
        ).forEach { filter -> assertEquals(filter, DocumentFilter.restore(filter.save())) }
        assertEquals(DocumentFilter(), DocumentFilter.restore(null))
        assertEquals(DocumentFilter(), DocumentFilter.restore(listOf("a")))
    }

    @Test
    fun `the tags in use are the types in their order and the user's own from A to Z`() {
        val inUse = tagsInUse(library + document("x", tags = listOf("Écran", "receipt", "apple")), Locale.ENGLISH)
        assertEquals(listOf(DocumentType.RECEIPT, DocumentType.BILL, DocumentType.TICKET), inUse.types)
        assertEquals(listOf("apple", "Écran", "home", "Trip"), inUse.own)
        assertEquals(TagsInUse(), tagsInUse(emptyList()))
    }

    @Test
    fun `reminders are listed by their day, overdue first`() {
        fun due(id: String, date: LocalDate) = document(id).copy(reminder = Reminder(date, ReminderKind.DUE))
        val documents = listOf(due("later", today.plusDays(9)), document("none"), due("past", today.minusDays(3)), due("b", today), due("a", today))
        assertEquals(listOf("past", "a", "b", "later"), documentsIn(LibraryView.Reminders, documents).map { it.id })
        assertTrue(documentsIn(LibraryView.Reminders, library).isEmpty())
        assertEquals(LibraryView.Reminders, LibraryView.restore(LibraryView.Reminders.save()))
        assertEquals(LibraryView.Folder("reminders"), LibraryView.restore(LibraryView.Folder("reminders").save()))
    }
}

internal fun document(
    id: String,
    title: String = id,
    captured: String = "2026-11-15T10:00:00Z",
    tags: List<String> = emptyList(),
) = Document(
    id = id,
    title = title,
    tags = tags,
    pageCount = 1,
    sizeBytes = null,
    capturedAt = Instant.parse(captured),
    updatedAt = Instant.parse(captured),
    syncState = SyncState.SYNCED,
    hasUnsyncedChanges = false,
    syncError = null,
    storedOnDevice = true,
)
