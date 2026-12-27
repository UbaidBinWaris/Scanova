package app.scanova.feature.tools.navigation

import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.toRoute
import app.scanova.core.data.export.ExportFormat
import app.scanova.core.data.model.AppTool
import app.scanova.core.designsystem.owner.DocumentGuard
import app.scanova.feature.tools.R
import app.scanova.feature.tools.card.ContactRoute
import app.scanova.feature.tools.code.CodeReaderRoute
import app.scanova.feature.tools.common.SheetDialogProperties
import app.scanova.feature.tools.duplicates.DuplicatesRoute
import app.scanova.feature.tools.form.FormRoute
import app.scanova.feature.tools.home.ToolsRoute
import app.scanova.feature.tools.importer.ImportRoute
import app.scanova.feature.tools.merge.MergeRoute
import app.scanova.feature.tools.pick.PickDocumentRoute
import app.scanova.feature.tools.receipts.ReceiptsRoute
import app.scanova.feature.tools.share.ShareSheetRoute
import app.scanova.feature.tools.share.SheetPurpose
import app.scanova.feature.tools.split.SplitRoute
import app.scanova.feature.tools.text.ExtractTextRoute
import kotlinx.serialization.Serializable

/** The Tools tab: every tool, grouped. */
@Serializable
data object ToolsDestination

/** One tool's flow (pick photos or files, choose documents to merge, …). [files]: content URIs already chosen, for "Import files" and "Fill in form". */
@Serializable
data class ToolFlowDestination(val tool: AppTool, val files: List<String> = emptyList())

/** Share one or more documents: as PDF, as separate images, or as one long image. */
@Serializable
data class ShareDestination(val documentIds: List<String>)

/** Save one or more documents to the device: as PDF, JPEG per page, one long JPEG, or text. */
@Serializable
data class SaveDestination(val documentIds: List<String>)

/** A document's text, to read, copy, share or save as a text file. */
@Serializable
data class ExtractTextDestination(val documentId: String)

/** The contact on a scanned business card, on its way to the phone's contacts. */
@Serializable
data class ContactDestination(val documentId: String)

/** Tools tab → "Share as images": pick a document first. */
@Serializable
internal data object ShareAsImagesDestination

/**
 * The share sheet opened on a chosen format ([format]: an [ExportFormat] name;
 * kept a plain string so release builds need no keep rule for the enum).
 */
@Serializable
internal data class ShareWithFormatDestination(
    val documentIds: List<String>,
    val format: String,
    val startWithPassword: Boolean = false,
    val startPrinting: Boolean = false,
)

fun NavController.navigateToTool(tool: AppTool) = navigate(ToolFlowDestination(tool))

/** "Import files" for the widget or a shortcut. An import that is on screen already is left as it is. */
fun NavController.navigateToChooseFiles() {
    val onScreen = currentBackStackEntry?.takeIf { it.destination.hasRoute<ToolFlowDestination>() }?.toRoute<ToolFlowDestination>()
    if (onScreen?.tool != AppTool.IMPORT_FILES) navigateToTool(AppTool.IMPORT_FILES)
}

/** Imports files shared by another app: like "Import files", without the picker. */
fun NavController.navigateToImport(files: List<String>) = navigate(ToolFlowDestination(AppTool.IMPORT_FILES, files))

fun NavController.navigateToShare(documentIds: List<String>) = navigate(ShareDestination(documentIds))

/** "Save to device": choose PDF, JPEG, long JPEG or text, then where on the device. */
fun NavController.navigateToSave(documentIds: List<String>) = navigate(SaveDestination(documentIds))

fun NavController.navigateToExtractText(documentId: String) = navigate(ExtractTextDestination(documentId))

fun NavController.navigateToContact(documentId: String) = navigate(ContactDestination(documentId))

/**
 * The tools feature.
 *
 * @param guard keeps private documents from anyone but the phone's owner.
 * @param onScan opens the camera: for pages, or for what a scanning tool ([AppTool.ID_CARD],
 *   [AppTool.SCAN_BOOK], [AppTool.SCAN_WHITEBOARD], [AppTool.SCAN_CARD]) scans.
 * @param onOpenDocument shows a document (e.g. the one a tool just made).
 * @param onSignDocument opens a document's page editor at the signature and pens.
 * @param onShareWithPeople goes on from the share sheet to links and shared folders.
 * @param onImportPhotos starts the scanner's photo import: picked pictures ([pictureUris], or
 *   the photo picker when empty) are trimmed, straightened and enhanced like camera photos.
 */
fun NavGraphBuilder.toolsScreens(
    navController: NavController,
    guard: DocumentGuard,
    onScan: (tool: AppTool?) -> Unit,
    onOpenDocument: (documentId: String) -> Unit,
    onSignDocument: (documentId: String) -> Unit,
    onShareWithPeople: (documentIds: List<String>) -> Unit,
    onImportPhotos: (pictureUris: List<String>) -> Unit = {},
) {
    composable<ToolsDestination> {
        ToolsRoute(
            onScan = { onScan(null) },
            onTool = { tool ->
                when (tool) {
                    AppTool.ID_CARD, AppTool.SCAN_BOOK, AppTool.SCAN_WHITEBOARD, AppTool.SCAN_CARD -> onScan(tool)
                    // Photos are scanned, not filed: the scanner finds and trims each page.
                    AppTool.IMPORT_IMAGES -> onImportPhotos(emptyList())
                    else -> navController.navigateToTool(tool)
                }
            },
            onShareAsImages = { navController.navigate(ShareAsImagesDestination) },
        )
    }

    composable<ToolFlowDestination> { entry ->
        // A finished flow leaves the back stack, so "back" from its result returns to where the tool was started.
        val close = { navController.popIfCurrent(entry) }
        val thenOpen = { id: String ->
            close()
            onOpenDocument(id)
        }
        when (val tool = entry.toRoute<ToolFlowDestination>().tool) {
            AppTool.IMPORT_FILES, AppTool.UNLOCK_PDF -> ImportRoute(
                unlocking = tool == AppTool.UNLOCK_PDF,
                onClose = close,
                onOpenDocument = thenOpen,
                onScanPictures = { uris ->
                    close()
                    onImportPhotos(uris)
                },
                onFillForm = { uri -> navController.replaceTool(ToolFlowDestination(AppTool.FILL_FORM, listOf(uri))) },
            )
            // Normally sent straight to the photo import by the app; handled here too so no route is a dead end.
            AppTool.IMPORT_IMAGES -> LaunchedEffect(Unit) {
                close()
                onImportPhotos(emptyList())
            }
            AppTool.MERGE_PDF -> MergeRoute(onClose = close, onScan = { onScan(null) }, onMerged = thenOpen)
            AppTool.SPLIT_PDF -> SplitRoute(onClose = close, onScan = { onScan(null) }, onOpenDocument = thenOpen)
            AppTool.EXTRACT_TEXT -> PickDocumentRoute(
                title = R.string.feature_tools_extract_text,
                hint = R.string.feature_tools_extract_text_pick_hint,
                onBack = close,
                onScan = { onScan(null) },
                onPicked = { id -> navController.replaceTool(ExtractTextDestination(id)) },
            )
            AppTool.SIGN_PDF -> PickDocumentRoute(
                title = R.string.feature_tools_sign,
                hint = R.string.feature_tools_sign_pick_hint,
                onBack = close,
                onScan = { onScan(null) },
                onPicked = { id ->
                    // The editor on top of the document, so finishing shows the signed page.
                    thenOpen(id)
                    onSignDocument(id)
                },
            )
            AppTool.FILL_FORM -> FormRoute(
                onClose = close,
                onScan = { onScan(null) },
                onOpenDocument = thenOpen,
                onWriteOn = { id ->
                    thenOpen(id)
                    onSignDocument(id)
                },
            )
            AppTool.RECEIPTS -> ReceiptsRoute(onClose = close, onScan = { onScan(null) })
            // Stays open below the document, so the copies can be looked at one after another.
            AppTool.FIND_DUPLICATES -> DuplicatesRoute(onClose = close, onOpenDocument = onOpenDocument)
            AppTool.PROTECT_PDF -> PickDocumentRoute(
                title = R.string.feature_tools_protect,
                hint = R.string.feature_tools_protect_pick_hint,
                onBack = close,
                onScan = { onScan(null) },
                onPicked = { id ->
                    navController.replaceTool(
                        ShareWithFormatDestination(listOf(id), ExportFormat.PDF.name, startWithPassword = true),
                    )
                },
            )
            AppTool.PRINT -> PickDocumentRoute(
                title = R.string.feature_tools_print,
                hint = R.string.feature_tools_print_pick_hint,
                onBack = close,
                onScan = { onScan(null) },
                onPicked = { id ->
                    navController.replaceTool(
                        ShareWithFormatDestination(listOf(id), ExportFormat.PDF.name, startPrinting = true),
                    )
                },
            )
            AppTool.READ_CODE -> CodeReaderRoute(onBack = close)
            // Normally sent straight to the camera by the app; handled here too so no route is a dead end.
            AppTool.ID_CARD, AppTool.SCAN_BOOK, AppTool.SCAN_WHITEBOARD, AppTool.SCAN_CARD -> LaunchedEffect(Unit) {
                close()
                onScan(tool)
            }
        }
    }

    composable<ShareAsImagesDestination> { entry ->
        PickDocumentRoute(
            title = R.string.feature_tools_share_as_images,
            hint = R.string.feature_tools_share_as_images_pick_hint,
            onBack = { navController.popIfCurrent(entry) },
            onScan = { onScan(null) },
            onPicked = { id ->
                navController.navigate(ShareWithFormatDestination(listOf(id), ExportFormat.IMAGES.name)) {
                    popUpTo<ShareAsImagesDestination> { inclusive = true }
                }
            },
        )
    }

    dialog<ShareDestination>(dialogProperties = SheetDialogProperties) { entry ->
        val documentIds = entry.toRoute<ShareDestination>().documentIds
        val close = { navController.popIfCurrent(entry) }
        guard(documentIds, true, close) {
            ShareSheetRoute(
                documentIds = documentIds,
                initialFormat = null,
                onClose = close,
                onShareWithPeople = { onShareWithPeople(documentIds) },
            )
        }
    }

    dialog<SaveDestination>(dialogProperties = SheetDialogProperties) { entry ->
        val documentIds = entry.toRoute<SaveDestination>().documentIds
        val close = { navController.popIfCurrent(entry) }
        guard(documentIds, true, close) {
            ShareSheetRoute(documentIds = documentIds, initialFormat = null, purpose = SheetPurpose.SAVE, onClose = close)
        }
    }

    dialog<ShareWithFormatDestination>(dialogProperties = SheetDialogProperties) { entry ->
        val route = entry.toRoute<ShareWithFormatDestination>()
        val close = { navController.popIfCurrent(entry) }
        guard(route.documentIds, true, close) {
            ShareSheetRoute(
                documentIds = route.documentIds,
                initialFormat = ExportFormat.entries.firstOrNull { it.name == route.format },
                startWithPassword = route.startWithPassword,
                startPrinting = route.startPrinting,
                onClose = close,
            )
        }
    }

    composable<ExtractTextDestination> { entry ->
        val close = { navController.popIfCurrent(entry) }
        guard(listOf(entry.toRoute<ExtractTextDestination>().documentId), false, close) {
            ExtractTextRoute(onBack = close)
        }
    }

    composable<ContactDestination> { entry ->
        val close = { navController.popIfCurrent(entry) }
        guard(listOf(entry.toRoute<ContactDestination>().documentId), false, close) {
            ContactRoute(onDone = close)
        }
    }
}

/** Goes on to [route] in place of the tool's document picker, so "back" returns to where the tool was started. */
private fun NavController.replaceTool(route: Any) = navigate(route) {
    popUpTo<ToolFlowDestination> { inclusive = true }
}

/** Pops [entry] only while it is on top, so a late or repeated callback never pops the screen below it. */
private fun NavController.popIfCurrent(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}
