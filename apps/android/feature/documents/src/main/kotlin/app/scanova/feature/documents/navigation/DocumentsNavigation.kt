package app.scanova.feature.documents.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.scanova.core.data.model.AppTool
import app.scanova.core.designsystem.theme.fitsTwoPanes
import app.scanova.core.designsystem.theme.windowSize
import app.scanova.feature.documents.beside.BesideDocument
import app.scanova.feature.documents.beside.ListAndDocument
import app.scanova.feature.documents.beside.OpenBeside
import app.scanova.feature.documents.files.FilesRoute
import app.scanova.feature.documents.home.HomeRoute
import app.scanova.feature.documents.privacy.PrivateGuard
import app.scanova.feature.documents.viewer.ViewerRoute
import kotlinx.serialization.Serializable

/** The Home tab: search, quick actions, recent documents. Where the app starts. */
@Serializable
data object HomeDestination

/** The Files tab: every document, sortable, selectable. */
@Serializable
data object FilesDestination

/** One document. [find]: words to show in it, when it was opened from a search. [page]: where to start, counted from 0. */
@Serializable
data class ViewerDestination(val documentId: String, val find: String = "", val page: Int = 0)

fun NavController.navigateToDocument(documentId: String) = navigate(ViewerDestination(documentId))

/** Switches to the Files tab the way the bottom bar does, so each tab keeps its own back stack. */
private fun NavController.showFilesTab() = navigate(FilesDestination) {
    popUpTo(HomeDestination) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/**
 * The documents feature: Home, Files, the document viewer and what is shared
 * with other people ([sharingScreens]). Everything that
 * belongs to another feature is reached through a callback; the app module
 * decides where each one goes.
 *
 * @param onScan opens the camera.
 * @param onTool starts a tool (import, ID card, merge, …).
 * @param onEditDocument opens the page editor (crop, filters, markup) at a page.
 * @param onShareDocuments opens the share sheet (PDF, images, long image) for one or more documents.
 * @param onExtractText shows a document's text to copy or share.
 * @param onSaveDocuments opens "Save to device" (PDF, JPEG, long JPEG or text) for one or more documents.
 * @param onAddContact takes what a scanned business card says to the phone's contacts.
 * @param onSignIn opens sign-in (Home's "Back up" chip, sharing).
 * @param onCreateAccount opens sign-up (sharing).
 * @param onFullScreenChange a document beside its list was given the whole window, or gave it back.
 * @param onOpenSettings is kept for the app's wiring; the Me tab now offers it, so these
 *   screens no longer need it.
 */
@Suppress("UNUSED_PARAMETER")
fun NavGraphBuilder.documentsScreens(
    navController: NavController,
    onScan: () -> Unit,
    onTool: (AppTool) -> Unit,
    onEditDocument: (documentId: String, pageIndex: Int) -> Unit,
    onShareDocuments: (documentIds: List<String>) -> Unit,
    onExtractText: (documentId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onSaveDocuments: (documentIds: List<String>) -> Unit = {},
    onAddContact: (documentId: String) -> Unit = {},
    onFullScreenChange: (Boolean) -> Unit = {},
) {
    val documentBeside: @Composable (ViewerDestination, BesideDocument) -> Unit = { destination, beside ->
        PrivateGuard(listOf(destination.documentId), inDialog = false, onLeave = beside.onClose) {
            ViewerRoute(
                destination = destination,
                onBack = beside.onClose,
                onEditDocument = { documentId, pageIndex ->
                    beside.onWorkingOnIt()
                    onEditDocument(documentId, pageIndex)
                },
                onShareDocument = { documentId ->
                    beside.onWorkingOnIt()
                    onShareDocuments(listOf(documentId))
                },
                onExtractText = { documentId ->
                    beside.onWorkingOnIt()
                    onExtractText(documentId)
                },
                onSaveDocument = { documentId ->
                    beside.onWorkingOnIt()
                    onSaveDocuments(listOf(documentId))
                },
                onAddContact = { documentId ->
                    beside.onWorkingOnIt()
                    onAddContact(documentId)
                },
                onPageShown = beside.onPageShown,
                beside = beside,
            )
        }
    }
    composable<HomeDestination> { entry ->
        ListAndDocument(
            beside = remember(entry) { OpenBeside(entry.savedStateHandle) },
            onOpenAlone = navController::navigate,
            onFullScreenChange = onFullScreenChange,
            alwaysTwoPanes = false,
            document = documentBeside,
        ) { beside ->
            HomeRoute(
                onScan = onScan,
                onTool = onTool,
                beside = beside,
                onShowFiles = navController::showFilesTab,
                onSignIn = onSignIn,
            )
        }
    }
    composable<FilesDestination> { entry ->
        var emptyLibrary by remember { mutableStateOf(false) }
        ListAndDocument(
            beside = remember(entry) { OpenBeside(entry.savedStateHandle) },
            onOpenAlone = navController::navigate,
            onFullScreenChange = onFullScreenChange,
            // With no documents at all there is nothing to choose from either.
            alwaysTwoPanes = !emptyLibrary,
            document = documentBeside,
        ) { beside ->
            FilesRoute(
                onScan = onScan,
                onImport = { onTool(AppTool.IMPORT_IMAGES) },
                beside = beside,
                onEmptyLibraryChange = { emptyLibrary = it },
                onShareDocuments = { ids -> if (ids.isNotEmpty()) onShareDocuments(ids) },
                onShowShared = navController::navigateToShared,
                onSaveDocuments = { ids -> if (ids.isNotEmpty()) onSaveDocuments(ids) },
            )
        }
    }
    sharingScreens(navController = navController, onSignIn = onSignIn, onCreateAccount = onCreateAccount)
    composable<ViewerDestination> { entry ->
        val destination = entry.toRoute<ViewerDestination>()
        val list = remember(entry) { navController.listUnder(entry) }
        if (list != null && windowSize().fitsTwoPanes) {
            // On top of a list with room beside it (a scan just saved, a tablet just turned): shown there.
            LaunchedEffect(entry) {
                OpenBeside(list.savedStateHandle).open(destination.copy(page = entry.savedStateHandle[PAGE_SHOWN] ?: destination.page))
                if (navController.currentBackStackEntry == entry) navController.popBackStack()
            }
        } else {
            PrivateGuard(listOf(destination.documentId), inDialog = false, onLeave = { navController.popBackStack() }) {
                ViewerRoute(
                    destination = destination,
                    onBack = { navController.popBackStack() },
                    onEditDocument = onEditDocument,
                    onShareDocument = { documentId -> onShareDocuments(listOf(documentId)) },
                    onExtractText = onExtractText,
                    onSaveDocument = { documentId -> onSaveDocuments(listOf(documentId)) },
                    onAddContact = onAddContact,
                    onPageShown = { page -> entry.savedStateHandle[PAGE_SHOWN] = page },
                )
            }
        }
    }
}

/** The list of documents (Home or Files) that [viewer] was opened on top of, if it was. */
private fun NavController.listUnder(viewer: NavBackStackEntry): NavBackStackEntry? =
    previousBackStackEntry?.takeIf {
        currentBackStackEntry == viewer &&
            (it.destination.hasRoute<HomeDestination>() || it.destination.hasRoute<FilesDestination>())
    }

/** The page that is being read in a [ViewerDestination]. */
private const val PAGE_SHOWN = "page_shown"
