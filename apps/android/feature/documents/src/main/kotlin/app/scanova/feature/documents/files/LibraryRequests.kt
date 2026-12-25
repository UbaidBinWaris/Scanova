package app.scanova.feature.documents.files

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Asks the Files tab to show a part of the library ("See all" and the folders
 * on Home). Not a route argument: a tab comes back as it was left, so
 * arguments given while switching to it are ignored.
 */
@Singleton
internal class LibraryRequests @Inject constructor() {
    private val mutableView = MutableStateFlow<LibraryView?>(null)
    val view: StateFlow<LibraryView?> = mutableView.asStateFlow()

    fun show(view: LibraryView) {
        mutableView.value = view
    }

    /** The Files tab shows it now. */
    fun onShown() {
        mutableView.value = null
    }
}
