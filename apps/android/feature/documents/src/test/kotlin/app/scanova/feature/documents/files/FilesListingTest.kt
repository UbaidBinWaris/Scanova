package app.scanova.feature.documents.files

import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.feature.documents.sharing.document
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FilesListingTest {

    private val lease = document("lease").copy(folder = "Home", tags = listOf("flat"))
    private val diagnosis = document("diagnosis").copy(
        folder = "Home",
        tags = listOf("health"),
        favorite = true,
        reminder = Reminder(LocalDate.of(2027, 1, 31), ReminderKind.entries.first(), daysBefore = 1),
        isPrivate = true,
    )
    private val oldBill = document("old bill").copy(trashedAt = Instant.ofEpochSecond(10))
    private val oldLetter = document("old letter").copy(trashedAt = Instant.ofEpochSecond(20), isPrivate = true)
    private val listing = FilesListing(libraryOf(listOf(lease, diagnosis, oldBill, oldLetter)))

    private suspend fun listed(shown: Shown, words: String = ""): List<String> =
        listing.listed(flowOf(shown), flowOf(words), flowOf(DocumentSort.NEWEST), flowOf(DocumentFilter())).first().documents.map { it.id }

    @Test
    fun `an open private folder does not bring its documents into the rest of the library`() = runTest {
        val others = listOf(LibraryView.All, LibraryView.Favorites, LibraryView.Folder("Home"), LibraryView.Reminders)
        for (view in others) {
            assertFalse("in $view", "diagnosis" in listed(Shown.of(view, privateIsOpen = true)))
        }
        assertEquals(emptyList<String>(), listed(Shown.of(LibraryView.All, privateIsOpen = true), words = "diagnosis"))
    }

    @Test
    fun `the private folder lists its documents once it is open, and nothing before`() = runTest {
        assertEquals(emptyList<String>(), listed(Shown.of(LibraryView.Private, privateIsOpen = false)))
        assertEquals(listOf("diagnosis"), listed(Shown.of(LibraryView.Private, privateIsOpen = true)))
    }

    @Test
    fun `locking takes the documents off the screen`() = runTest {
        val shown = MutableStateFlow(Shown.of(LibraryView.Private, privateIsOpen = true))
        val seen = mutableListOf<Listing>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            listing.listed(shown, flowOf(""), flowOf(DocumentSort.NEWEST), flowOf(DocumentFilter())).toList(seen)
        }
        shown.value = Shown.of(LibraryView.Private, privateIsOpen = false)
        assertEquals(listOf(listOf("diagnosis"), emptyList()), seen.map { listing -> listing.documents.map { it.id } })
        assertTrue(seen.last().shown.isLocked)
    }

    @Test
    fun `the trash has private documents only while the folder is open`() = runTest {
        assertEquals(listOf("old bill"), listed(Shown.of(LibraryView.Trash, privateIsOpen = false)))
        assertEquals(listOf("old letter", "old bill"), listed(Shown.of(LibraryView.Trash, privateIsOpen = true)))
    }

    @Test
    fun `the tags to filter by give nothing private away`() = runTest {
        suspend fun tags(view: LibraryView, isOpen: Boolean) = listing.tags(flowOf(Shown.of(view, isOpen))).first()
        val open = tagsInUse(listOf(lease))
        assertEquals(open, tags(LibraryView.All, isOpen = true))
        assertEquals(open, tags(LibraryView.Private, isOpen = false))
        assertEquals(tagsInUse(listOf(diagnosis)), tags(LibraryView.Private, isOpen = true))
    }

    @Test
    fun `the private folder is a part of the library like the others when the app comes back`() {
        assertEquals(LibraryView.Private, LibraryView.restore(LibraryView.Private.save()))
        // Not a folder somebody happened to name so.
        assertEquals(LibraryView.Folder("private"), LibraryView.restore(LibraryView.Folder("private").save()))
    }

    /** A library that keeps its private documents apart, as the real one does. Titles are searched. */
    private fun libraryOf(all: List<Document>): DocumentRepository {
        fun list(private: Boolean, trashed: Boolean, words: String = ""): Flow<List<Document>> =
            flowOf(all.filter { it.isPrivate == private && (it.trashedAt != null) == trashed && words in it.title })
        return Proxy.newProxyInstance(
            DocumentRepository::class.java.classLoader,
            arrayOf(DocumentRepository::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "observeDocuments" -> list(private = false, trashed = false, words = arguments[0] as String)
                "observePrivateDocuments" -> list(private = true, trashed = false, words = arguments[0] as String)
                "observeTrash" -> list(private = false, trashed = true)
                "observePrivateTrash" -> list(private = true, trashed = true)
                else -> error("not asked for: ${method.name}")
            }
        } as DocumentRepository
    }
}
