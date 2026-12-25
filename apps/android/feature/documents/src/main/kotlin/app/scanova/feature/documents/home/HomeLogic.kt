package app.scanova.feature.documents.home

import app.scanova.core.data.documents.distinctFolders
import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.data.model.Document

/** How many documents "Recent documents" shows; "See all" leads to the rest. */
internal const val RECENT_COUNT = 6

/** How many covers the favourites row holds; "See all" leads to the rest. */
internal const val FAVORITE_COUNT = 12

/** The newest documents first, at most [limit] of them. */
internal fun recentDocuments(documents: List<Document>, limit: Int = RECENT_COUNT): List<Document> =
    documents.sortedWith(compareByDescending<Document> { it.capturedAt }.thenBy { it.id }).take(limit)

/** The favourites, newest first, at most [limit] of them. */
internal fun favoriteDocuments(documents: List<Document>, limit: Int = FAVORITE_COUNT): List<Document> =
    recentDocuments(documents.filter { it.favorite }, limit)

/** A folder on Home, and how many documents are filed in it. */
internal data class FolderSummary(val name: String, val documentCount: Int)

/** Every folder in use, A to Z. */
internal fun folderSummaries(documents: List<Document>): List<FolderSummary> =
    distinctFolders(documents.map { it.folder }).map { name ->
        FolderSummary(name, documents.count { isSameFolder(it.folder, name) })
    }

/** What a search returned, and for which (trimmed) words. */
internal data class SearchAnswer(
    val query: String,
    val documents: List<Document>,
    /** The search could not run (the local database could not be read). */
    val failed: Boolean = false,
)

/** What Home shows below the search field. */
internal sealed interface SearchState {
    /** Nothing typed: Home shows its quick actions, favourites, folders and recent documents. */
    data object Inactive : SearchState

    /** Words typed, no answer yet. */
    data object Searching : SearchState

    data object Failed : SearchState

    /**
     * Matching documents (empty: nothing found). [upToDate] is false while the
     * answer still belongs to the previous words, so the list does not flash
     * empty on every keystroke.
     */
    data class Results(val documents: List<Document>, val upToDate: Boolean) : SearchState
}

internal fun searchState(query: String, answer: SearchAnswer?): SearchState {
    val wanted = query.trim()
    return when {
        wanted.isEmpty() -> SearchState.Inactive
        answer == null -> SearchState.Searching
        answer.failed -> if (answer.query == wanted) SearchState.Failed else SearchState.Searching
        else -> SearchState.Results(answer.documents, upToDate = answer.query == wanted)
    }
}
