package app.scanova.feature.documents.beside

import androidx.lifecycle.SavedStateHandle
import app.scanova.feature.documents.navigation.ViewerDestination
import kotlinx.coroutines.flow.StateFlow

/**
 * The document that is open beside a list (Home or Files). Kept with the list's
 * own screen, so it is still there after turning the tablet, switching tabs or
 * a restart of the app.
 */
internal class OpenBeside(private val saved: SavedStateHandle) {

    /** Null while nothing is open. Turn it into a destination with [destination]. */
    val opened: StateFlow<ArrayList<String>?> = saved.getStateFlow(OPENED, null)

    /**
     * The reader was with this document last, not on another tab. Only then it comes
     * along when the window becomes too narrow for two: nobody expects a document
     * they left open on Home to jump up when they return to Home later.
     */
    val inSight: Boolean get() = saved[IN_SIGHT] ?: false

    private var workingOnIt = false

    fun open(document: ViewerDestination) {
        saved[IN_SIGHT] = true
        saved[PAGE] = document.page
        saved[OPENED] = arrayListOf(document.documentId, document.find)
    }

    fun close() {
        saved[OPENED] = null
    }

    /** The page that is being read, for when the document moves to a screen of its own. */
    fun onPageShown(page: Int) {
        saved[PAGE] = page
    }

    fun onShown() {
        workingOnIt = false
        saved[IN_SIGHT] = true
    }

    /** The document is edited, shared or the like: another screen comes on top, and then the reader is back. */
    fun onWorkingOnIt() {
        workingOnIt = true
    }

    fun onHidden() {
        if (!workingOnIt) saved[IN_SIGHT] = false
    }

    /** What [opened] stands for, at the page that is being read. */
    fun destination(opened: List<String>): ViewerDestination =
        ViewerDestination(documentId = opened[0], find = opened[1], page = saved[PAGE] ?: 0)

    private companion object {
        const val OPENED = "beside_opened"
        const val PAGE = "beside_page"
        const val IN_SIGHT = "beside_in_sight"
    }
}
