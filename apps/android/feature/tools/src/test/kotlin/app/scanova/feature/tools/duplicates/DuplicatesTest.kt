package app.scanova.feature.tools.duplicates

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.SyncState
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicatesTest {

    private fun document(id: String, day: Int = 1, pages: Int = 1, folder: String = "", favorite: Boolean = false) = Document(
        id = id,
        title = id,
        tags = emptyList(),
        pageCount = pages,
        sizeBytes = null,
        capturedAt = Instant.parse("2026-11-%02dT10:00:00Z".format(day)),
        updatedAt = Instant.parse("2026-11-%02dT10:00:00Z".format(day)),
        syncState = SyncState.SYNCED,
        hasUnsyncedChanges = false,
        syncError = null,
        storedOnDevice = true,
        folder = folder,
        favorite = favorite,
    )

    /** Groups [documents], of which the [pairs] are the same. */
    private fun groups(documents: List<Document>, vararg pairs: Pair<String, SameBy>): List<DuplicateGroup> = runBlocking {
        val same = pairs.toMap()
        Duplicates.groups(documents) { one, other -> same["${one.id}${other.id}"] ?: same["${other.id}${one.id}"] }
    }

    private fun DuplicateGroup.ids() = documents.map { it.id }

    @Test
    fun `documents without a double are not listed`() {
        assertTrue(groups(listOf(document("a"), document("b"))).isEmpty())
    }

    @Test
    fun `the oldest is kept, unless another one was worked on or has more pages`() {
        val same = "ab" to SameBy.TEXT
        assertEquals(listOf("a", "b"), groups(listOf(document("b", day = 2), document("a", day = 1)), same).single().ids())
        assertEquals(listOf("b", "a"), groups(listOf(document("a", day = 1), document("b", day = 2, pages = 3)), same).single().ids())
        assertEquals(listOf("b", "a"), groups(listOf(document("a", day = 1, pages = 3), document("b", day = 2, folder = "Home")), same).single().ids())
    }

    @Test
    fun `every document of a group is the same as each of the others`() {
        val three = listOf(document("a", 1), document("b", 2), document("c", 3))
        assertEquals(listOf("a", "b"), groups(three, "ab" to SameBy.TEXT, "bc" to SameBy.TEXT).single().ids())
        assertEquals(listOf("a", "b", "c"), groups(three, "ab" to SameBy.TEXT, "bc" to SameBy.TEXT, "ac" to SameBy.TEXT).single().ids())
    }

    @Test
    fun `only the very same pages are ticked beforehand`() {
        val three = listOf(document("a", 1), document("b", 2), document("c", 3))
        val exact = groups(three, "ab" to SameBy.PAGES, "bc" to SameBy.PAGES, "ac" to SameBy.PAGES).single()
        assertEquals(listOf("b", "c"), exact.spare.map { it.id })
        // One of them only has the same text: it may be the signed one.
        val mixed = groups(three, "ab" to SameBy.PAGES, "bc" to SameBy.TEXT, "ac" to SameBy.TEXT).single()
        assertEquals(SameBy.TEXT, mixed.by)
        assertTrue(mixed.spare.isEmpty())
    }

    @Test
    fun `a copy that left the library leaves its group, and comes back with it`() {
        val all = listOf(document("a", 1), document("b", 2), document("c", 3), document("d", 4))
        val state = DuplicatesUiState(
            comparing = null,
            groups = groups(all, "ab" to SameBy.PAGES, "cd" to SameBy.PAGES),
            ticked = setOf("b", "d"),
        )
        val now = state.inLibrary(all.filterNot { it.id == "b" })
        assertEquals(listOf("c", "d"), now.groups.single().ids())
        assertEquals(setOf("d"), now.ticked)
        assertEquals(state, state.inLibrary(all))
    }

    @Test
    fun `a new name or folder is shown at once`() {
        val all = listOf(document("a", 1), document("b", 2))
        val state = DuplicatesUiState(comparing = null, groups = groups(all, "ab" to SameBy.PAGES))
        val renamed = listOf(all[0].copy(title = "Contract"), all[1])
        assertEquals("Contract", state.inLibrary(renamed).groups.single().documents.first().title)
    }
}
