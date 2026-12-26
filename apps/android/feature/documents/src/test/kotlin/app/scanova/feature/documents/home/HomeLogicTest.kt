package app.scanova.feature.documents.home

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.model.SyncState
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLogicTest {

    private val invoice = document("i", "Invoice")
    private val lease = document("l", "Lease")

    @Test
    fun `nothing typed shows the dashboard`() {
        assertEquals(SearchState.Inactive, searchState("", null))
        // Spaces alone are not a search, even with an old answer around.
        assertEquals(SearchState.Inactive, searchState("   ", SearchAnswer("lease", listOf(lease))))
    }

    @Test
    fun `typed words wait for their first answer`() {
        assertEquals(SearchState.Searching, searchState("inv", null))
    }

    @Test
    fun `an answer for the typed words is up to date`() {
        val state = searchState(" invoice ", SearchAnswer("invoice", listOf(invoice)))
        assertEquals(SearchState.Results(listOf(invoice), upToDate = true), state)
    }

    @Test
    fun `the previous answer stays on screen while the next one is on its way`() {
        val state = searchState("invoice 2026", SearchAnswer("invoice", listOf(invoice)))
        assertTrue(state is SearchState.Results)
        state as SearchState.Results
        assertFalse(state.upToDate)
        assertEquals(listOf(invoice), state.documents)
    }

    @Test
    fun `an empty up-to-date answer means nothing was found`() {
        assertEquals(SearchState.Results(emptyList(), upToDate = true), searchState("zzz", SearchAnswer("zzz", emptyList())))
    }

    @Test
    fun `a failed search is reported only for the words it was for`() {
        val failed = SearchAnswer("lease", emptyList(), failed = true)
        assertEquals(SearchState.Failed, searchState("lease", failed))
        assertEquals(SearchState.Searching, searchState("lease 2", failed))
    }

    @Test
    fun `recent documents are the newest few`() {
        val documents = (1..9).map { day -> document("d$day", "Doc $day", captured = "2026-11-%02dT08:00:00Z".format(day)) }
        val recent = recentDocuments(documents.shuffled(), limit = 6)
        assertEquals(listOf("d9", "d8", "d7", "d6", "d5", "d4"), recent.map { it.id })
        assertEquals(2, recentDocuments(documents.take(2)).size)
    }

    @Test
    fun `favourites are the starred documents, newest first`() {
        val documents = listOf(
            document("old", "Old", captured = "2026-01-01T08:00:00Z").copy(favorite = true),
            document("plain", "Plain"),
            document("new", "New").copy(favorite = true),
        )
        assertEquals(listOf("new", "old"), favoriteDocuments(documents).map { it.id })
        assertEquals(1, favoriteDocuments(documents, limit = 1).size)
    }

    @Test
    fun `folders are listed once, A to Z, with how much is in them`() {
        val documents = listOf(
            document("a", "A").copy(folder = "Work"),
            document("b", "B").copy(folder = "home"),
            document("c", "C").copy(folder = "Home"),
            document("d", "D"),
        )
        assertEquals(listOf("home" to 2, "work" to 1), folderSummaries(documents).map { it.name.lowercase() to it.documentCount })
        assertEquals(emptyList<FolderSummary>(), folderSummaries(listOf(document("d", "D"))))
    }

    // ── Coming up ───────────────────────────────────────────────────────

    private val today = LocalDate.of(2026, 12, 26)

    private fun due(id: String, inDays: Long, daysBefore: Int = 3) =
        document(id, id).copy(reminder = Reminder(today.plusDays(inDays), ReminderKind.DUE, daysBefore))

    private fun offered(id: String, inDays: Long) =
        document(id, id).copy(suggestedReminder = Reminder(today.plusDays(inDays), ReminderKind.DUE, 3))

    @Test
    fun `overdue comes first, then what is next, then the dates the phone found`() {
        val documents = listOf(offered("found", 1), due("soon", 2), invoice, due("past", -2), due("today", 0))
        assertEquals(listOf("past", "today", "soon"), comingUp(documents, today).map { it.document.id })
        val all = comingUp(documents, today, limit = 9)
        assertEquals(listOf("past", "today", "soon", "found"), all.map { it.document.id })
        assertEquals(listOf(false, false, false, true), all.map { it.offered })
    }

    @Test
    fun `days far away or long gone are no news`() {
        val documents = listOf(due("years", 1_800), due("ages ago", -31), offered("far", 61), offered("gone", -1))
        assertTrue(comingUp(documents, today).isEmpty())
        // Unless the user wanted to know this early.
        assertEquals(listOf("early"), comingUp(listOf(due("early", 200, daysBefore = 210)), today).map { it.document.id })
    }

    private fun document(id: String, title: String, captured: String = "2026-11-15T10:00:00Z") = Document(
        id = id,
        title = title,
        tags = emptyList(),
        pageCount = 2,
        sizeBytes = 1_000,
        capturedAt = Instant.parse(captured),
        updatedAt = Instant.parse(captured),
        syncState = SyncState.SYNCED,
        hasUnsyncedChanges = false,
        syncError = null,
        storedOnDevice = true,
    )
}
