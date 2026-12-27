package app.scanova.feature.documents.files

import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.data.model.Document

/** Which part of the library the Files tab shows. */
internal sealed interface LibraryView {
    data object All : LibraryView

    data object Favorites : LibraryView

    data class Folder(val name: String) : LibraryView

    /** The documents with a reminder, the nearest day first. */
    data object Reminders : LibraryView

    /** The private folder. Its documents are in no other part, and only shown once it is unlocked. */
    data object Private : LibraryView

    data object Trash : LibraryView

    /** As text, to survive the app being closed in the background. */
    fun save(): String = when (this) {
        All -> "all"
        Favorites -> "favorites"
        Reminders -> "reminders"
        Private -> "private"
        Trash -> "trash"
        is Folder -> FOLDER_PREFIX + name
    }

    companion object {
        private const val FOLDER_PREFIX = "folder:"

        fun restore(saved: String?): LibraryView = when {
            saved == "favorites" -> Favorites
            saved == "reminders" -> Reminders
            saved == "private" -> Private
            saved == "trash" -> Trash
            saved != null && saved.startsWith(FOLDER_PREFIX) -> Folder(saved.removePrefix(FOLDER_PREFIX))
            else -> All
        }
    }
}

/**
 * The [documents] of the library that belong to [view]. The trash is a list of its own, so nothing
 * here is in it; so is the private folder, whose documents are all of it.
 */
internal fun documentsIn(view: LibraryView, documents: List<Document>): List<Document> = when (view) {
    LibraryView.All, LibraryView.Private -> documents
    LibraryView.Favorites -> documents.filter { it.favorite }
    is LibraryView.Folder -> documents.filter { isSameFolder(it.folder, view.name) }
    LibraryView.Reminders -> byReminder(documents)
    LibraryView.Trash -> emptyList()
}

/** The documents that have a reminder: what is overdue first, then what comes next. */
internal fun byReminder(documents: List<Document>): List<Document> =
    documents.filter { it.reminder != null }.sortedWith(compareBy<Document> { it.reminder?.date }.thenBy { it.title }.thenBy { it.id })
