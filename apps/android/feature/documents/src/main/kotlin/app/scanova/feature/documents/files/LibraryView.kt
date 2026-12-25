package app.scanova.feature.documents.files

import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.data.model.Document

/** Which part of the library the Files tab shows. */
internal sealed interface LibraryView {
    data object All : LibraryView

    data object Favorites : LibraryView

    data class Folder(val name: String) : LibraryView

    data object Trash : LibraryView

    /** As text, to survive the app being closed in the background. */
    fun save(): String = when (this) {
        All -> "all"
        Favorites -> "favorites"
        Trash -> "trash"
        is Folder -> FOLDER_PREFIX + name
    }

    companion object {
        private const val FOLDER_PREFIX = "folder:"

        fun restore(saved: String?): LibraryView = when {
            saved == "favorites" -> Favorites
            saved == "trash" -> Trash
            saved != null && saved.startsWith(FOLDER_PREFIX) -> Folder(saved.removePrefix(FOLDER_PREFIX))
            else -> All
        }
    }
}

/** The [documents] of the library that belong to [view]. The trash is a list of its own, so nothing here is in it. */
internal fun documentsIn(view: LibraryView, documents: List<Document>): List<Document> = when (view) {
    LibraryView.All -> documents
    LibraryView.Favorites -> documents.filter { it.favorite }
    is LibraryView.Folder -> documents.filter { isSameFolder(it.folder, view.name) }
    LibraryView.Trash -> emptyList()
}
