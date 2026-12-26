package app.scanova.feature.documents.home

import app.scanova.core.data.documents.distinctFolders
import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.reminders.ReminderState
import app.scanova.core.data.reminders.stateOn
import java.time.LocalDate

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

/** How many documents "Coming up" shows; "See all" leads to the rest. */
internal const val COMING_UP_COUNT = 3

/** A document whose day is near. */
internal data class ComingUp(
    val document: Document,
    val reminder: Reminder,
    /** Not a reminder yet: the phone found the date on the document and offers it. */
    val offered: Boolean,
)

/**
 * The documents whose day is near: overdue first, then what comes next, then the dates the
 * phone found. A passport that expires in five years is no news today, and neither is a day
 * that has been left behind for a month; both stay in the list of all reminders.
 */
internal fun comingUp(documents: List<Document>, today: LocalDate, limit: Int = COMING_UP_COUNT): List<ComingUp> {
    val near = today.minusDays(DAYS_BEHIND)..today.plusDays(DAYS_AHEAD)
    val byDay = compareBy<ComingUp> { it.reminder.date }.thenBy { it.document.title }.thenBy { it.document.id }
    val set = documents.mapNotNull { document ->
        document.reminder
            ?.takeIf { it.date in near || it.stateOn(today) == ReminderState.SOON }
            ?.let { ComingUp(document, it, offered = false) }
    }
    val offered = documents.mapNotNull { document ->
        document.suggestedReminder
            ?.takeIf { it.date in near && it.date >= today }
            ?.let { ComingUp(document, it, offered = true) }
    }
    return (set.sortedWith(byDay) + offered.sortedWith(byDay)).take(limit)
}

private const val DAYS_BEHIND = 30L
private const val DAYS_AHEAD = 60L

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
