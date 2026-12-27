package app.scanova.feature.documents.files

import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** What of the library is on screen. */
internal data class Shown(
    val view: LibraryView,
    /** The private folder is unlocked, and it matters here: its documents may be listed. */
    val withPrivate: Boolean,
) {
    val isLocked: Boolean get() = view == LibraryView.Private && !withPrivate

    companion object {
        fun of(view: LibraryView, privateIsOpen: Boolean): Shown =
            Shown(view, withPrivate = privateIsOpen && (view == LibraryView.Private || view == LibraryView.Trash))
    }
}

/** The [documents] of the part of the library that is [shown]. */
internal data class Listing(val shown: Shown, val documents: List<Document>)

/**
 * Reads what the Files tab lists. Private documents only ever come out of here for a [Shown]
 * that may have them: not from a search, not from a folder or the reminders they also belong to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FilesListing(private val library: DocumentRepository) {

    fun listed(
        shown: Flow<Shown>,
        words: Flow<String>,
        sort: Flow<DocumentSort>,
        filter: Flow<DocumentFilter>,
    ): Flow<Listing> = shown.distinctUntilChanged().flatMapLatest { part ->
        val documents = when {
            part.isLocked -> flowOf(emptyList())
            part.view == LibraryView.Trash -> trash(part.withPrivate)
            else -> combine(words.flatMapLatest { matches(part, it) }, sort, filter) { documents, order, wanted ->
                val listed = filterDocuments(documentsIn(part.view, documents), wanted, LocalDate.now())
                // Reminders have an order of their own.
                if (part.view == LibraryView.Reminders) listed else sortDocuments(listed, order)
            }
        }
        documents.map { Listing(part, it) }
    }

    /** The tags to filter by are those of the documents on screen: private ones have theirs to themselves. */
    fun tags(shown: Flow<Shown>): Flow<TagsInUse> = shown
        .map { it.copy(view = if (it.view == LibraryView.Private && it.withPrivate) LibraryView.Private else LibraryView.All) }
        .distinctUntilChanged()
        .flatMapLatest { matches(it, words = "") }
        .map(::tagsInUse)
        .distinctUntilChanged()

    private fun matches(part: Shown, words: String): Flow<List<Document>> =
        if (part.view == LibraryView.Private) library.observePrivateDocuments(words) else library.observeDocuments(words)

    private fun trash(withPrivate: Boolean): Flow<List<Document>> =
        if (withPrivate) {
            combine(library.observeTrash(), library.observePrivateTrash()) { others, private ->
                (others + private).sortedByDescending { it.trashedAt }
            }
        } else {
            library.observeTrash()
        }
}
