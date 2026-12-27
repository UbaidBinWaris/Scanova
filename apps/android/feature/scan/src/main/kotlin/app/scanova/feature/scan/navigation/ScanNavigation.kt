package app.scanova.feature.scan.navigation

import androidx.compose.runtime.remember
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import androidx.navigation.toRoute
import app.scanova.core.designsystem.owner.DocumentGuard
import app.scanova.feature.scan.camera.CameraRoute
import app.scanova.feature.scan.crop.CropRoute
import app.scanova.feature.scan.editor.EditorRoute
import app.scanova.feature.scan.importer.PhotoImportRoute
import app.scanova.feature.scan.review.ReviewRoute
import app.scanova.feature.scan.session.CameraMode
import kotlinx.serialization.Serializable

/**
 * The scan flow: camera (pages one after another) → review (look, crop, order) → saved document.
 * Photos from the gallery enter the same flow through [navigateToPhotoImport].
 *
 * @property mode what is scanned: pages, both sides of an ID card, an open book or a whiteboard.
 * @property forContact a business card is scanned to add it to the contacts; handed back when it is saved.
 */
@Serializable
data class ScanGraph(val mode: CameraMode = CameraMode.DOCUMENT, val forContact: Boolean = false)

/** [adding]: opened from the review, to add to the scan or to take a page again. */
@Serializable
internal data class CameraDestination(val adding: Boolean = false)

/**
 * Photos into the scan: the photo picker, then the pages are prepared like
 * camera captures. [pictureUris]: photos another screen already picked
 * (content URIs as strings); empty: the picker opens.
 */
@Serializable
internal data class PhotoImportDestination(val pictureUris: List<String> = emptyList())

@Serializable
internal data class CropDestination(val pageId: String)

@Serializable
internal data object ReviewDestination

/**
 * Edit a saved document's pages (crop, rotate, filters, markup, order), starting
 * at [pageIndex]; [markup] starts with the pens, signature and text ("Sign PDF").
 */
@Serializable
data class EditorDestination(val documentId: String, val pageIndex: Int = 0, val markup: Boolean = false)

fun NavController.navigateToScan(mode: CameraMode = CameraMode.DOCUMENT, forContact: Boolean = false) = navigate(ScanGraph(mode, forContact))

/**
 * Opens the camera for the widget, a shortcut or the tile. A scan on screen gives
 * way to it instead of waiting under it: its pages are in the scan session, and the
 * new camera goes on with them.
 */
fun NavController.navigateToScanFromOutside(mode: CameraMode) {
    if (currentDestination?.hierarchy?.any { it.hasRoute<ScanGraph>() } == true) popBackStack<ScanGraph>(inclusive = true)
    navigateToScan(mode)
}

/**
 * Starts a scan from photos in the gallery: each picked photo is trimmed to
 * its page, straightened and enhanced like a camera capture, then reviewed.
 * [pictureUris] skips the picker for photos the user already chose elsewhere
 * (readable by this app, e.g. from the system's file picker).
 */
fun NavController.navigateToPhotoImport(pictureUris: List<String> = emptyList()) =
    navigate(PhotoImportDestination(pictureUris))

fun NavController.navigateToEditor(documentId: String, pageIndex: Int = 0, markup: Boolean = false) =
    navigate(EditorDestination(documentId, pageIndex, markup))

/**
 * @param onDocumentSaved called with the new document's id when the scan was saved, and whether it was scanned for the contacts.
 * @param onExit called when the user leaves the flow without saving.
 */
fun NavGraphBuilder.scanGraph(
    navController: NavController,
    onDocumentSaved: (documentId: String, forContact: Boolean) -> Unit,
    onExit: () -> Unit,
) {
    navigation<ScanGraph>(startDestination = CameraDestination()) {
        composable<CameraDestination> { entry ->
            // The mode the scan was started in is an argument of the whole flow.
            val mode = remember(entry) { navController.scan().mode }
            CameraRoute(
                mode = mode,
                adding = entry.toRoute<CameraDestination>().adding,
                onReview = { navController.showReviewInsteadOf<CameraDestination>() },
                onClose = onExit,
            )
        }
        composable<PhotoImportDestination> {
            PhotoImportRoute(
                onReview = { navController.showReviewInsteadOf<PhotoImportDestination>() },
                onClose = onExit,
            )
        }
        composable<CropDestination> {
            CropRoute(
                onDone = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }
        composable<ReviewDestination> {
            ReviewRoute(
                onAddPage = { navController.navigate(CameraDestination(adding = true)) },
                onAddPhotos = { navController.navigate(PhotoImportDestination()) },
                onAdjustPage = { pageId -> navController.navigate(CropDestination(pageId)) },
                onSaved = { documentId -> onDocumentSaved(documentId, navController.scan().forContact) },
                onDiscarded = onExit,
            )
        }
    }
}

/** What the scan on screen was started for. */
private fun NavController.scan(): ScanGraph = runCatching { getBackStackEntry<ScanGraph>().toRoute<ScanGraph>() }.getOrDefault(ScanGraph())

/**
 * Review is the hub of the flow: go back to it when it is already on the
 * stack, otherwise put it in place of the screen [T] (camera or photo import).
 */
private inline fun <reified T : Any> NavController.showReviewInsteadOf() {
    if (!popBackStack<ReviewDestination>(inclusive = false)) {
        navigate(ReviewDestination) {
            popUpTo<T> { inclusive = true }
        }
    }
}

/**
 * The page editor for saved documents.
 *
 * @param guard keeps private documents from anyone but the phone's owner.
 * @param onDone called when the editor closes (saved or not).
 */
fun NavGraphBuilder.editorScreens(guard: DocumentGuard, onDone: () -> Unit) {
    composable<EditorDestination> { entry ->
        guard(listOf(entry.toRoute<EditorDestination>().documentId), false, onDone) {
            EditorRoute(onDone = onDone)
        }
    }
}
