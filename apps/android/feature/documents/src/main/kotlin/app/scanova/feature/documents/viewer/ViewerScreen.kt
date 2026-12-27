package app.scanova.feature.documents.viewer

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.common.result.AppError
import app.scanova.core.data.documents.TRASH_RETENTION_DAYS
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.SyncState
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.IconTile
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.core.designsystem.owner.rememberOwnerRequest
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.ScanovaThemeInfo
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.designsystem.theme.isLow
import app.scanova.core.designsystem.theme.windowSize
import app.scanova.feature.documents.R
import app.scanova.feature.documents.beside.BesideDocument
import app.scanova.feature.documents.common.FolderBadge
import app.scanova.feature.documents.common.FolderDialog
import app.scanova.feature.documents.common.PrivateBadge
import app.scanova.feature.documents.common.ReadableWidth
import app.scanova.feature.documents.common.SearchTopBar
import app.scanova.feature.documents.common.SyncBadge
import app.scanova.feature.documents.common.SyncBadgeKind
import app.scanova.feature.documents.common.formatDate
import app.scanova.feature.documents.common.hairline
import app.scanova.feature.documents.common.rememberNotificationAccess
import app.scanova.feature.documents.common.syncBadgeKind
import app.scanova.feature.documents.navigation.ViewerDestination
import app.scanova.feature.documents.privacy.MoveToPrivateDialog
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * One document: its pages to swipe through with a strip of thumbnails, and the
 * actions on it at the bottom (edit, share, text, more).
 *
 * @param onSaveDocument opens "Save to device" for the document (PDF, JPEG, long JPEG or text).
 * @param onAddContact takes what a business card says to the phone's contacts.
 * @param onPageShown the page that is being read, counted from 0.
 * @param beside set when the document is shown next to a list instead of on a screen of its own.
 */
@Composable
internal fun ViewerRoute(
    destination: ViewerDestination,
    onBack: () -> Unit,
    onEditDocument: (documentId: String, pageIndex: Int) -> Unit,
    onShareDocument: (documentId: String) -> Unit,
    onExtractText: (documentId: String) -> Unit,
    onSaveDocument: (documentId: String) -> Unit,
    onAddContact: (documentId: String) -> Unit,
    onPageShown: (page: Int) -> Unit,
    beside: BesideDocument? = null,
    viewModel: ViewerViewModel = hiltViewModel<ViewerViewModel, ViewerViewModel.Factory> { it.create(destination) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.closed) {
        if (state.closed) onBack()
    }

    LifecycleResumeEffect(Unit) {
        viewModel.onResumed()
        onPauseOrDispose {}
    }
    val notificationAccess = rememberNotificationAccess(onAnswered = viewModel::onResumed)
    val setReminder = { reminder: Reminder ->
        viewModel.onSetReminder(reminder)
        // The first moment at which it is plain what the notifications are for.
        notificationAccess.ask()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val doneText = stringResource(R.string.feature_documents_reminder_done_message)
    val undo = stringResource(R.string.feature_documents_undo)
    LaunchedEffect(state.doneReminder) {
        val done = state.doneReminder ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(doneText, actionLabel = undo, duration = SnackbarDuration.Long)
        viewModel.onDoneShown()
        if (result == SnackbarResult.ActionPerformed) viewModel.onSetReminder(done)
    }
    val madePrivate = state.madePrivate
    val madePrivateText = when (madePrivate) {
        null -> null
        true -> pluralStringResource(R.plurals.feature_documents_private_moved_in, 1, 1)
        false -> pluralStringResource(R.plurals.feature_documents_private_moved_out, 1, 1)
    }
    LaunchedEffect(madePrivate) {
        if (madePrivateText != null) {
            snackbarHostState.showSnackbar(madePrivateText)
            viewModel.onMadePrivateShown()
        }
    }
    val askOwner = rememberOwnerRequest(stringResource(R.string.feature_documents_private_move))
    val moveToPrivate = { if (viewModel.privateIsOpen) viewModel.onMoveToPrivate() else askOwner(viewModel::onMoveToPrivate) }
    val editUnavailableText = stringResource(R.string.feature_documents_edit_unavailable)

    val pages = state.content as? ViewerContent.Pages
    val pagerState = rememberPagerState(initialPage = destination.page) { pages?.aspectRatios?.size ?: 0 }
    val currentOnPageShown by rememberUpdatedState(onPageShown)
    LaunchedEffect(pagerState, pages != null) {
        // While the pages load there are none to be on.
        if (pages != null) snapshotFlow { pagerState.currentPage }.collect { currentOnPageShown(it) }
    }
    val document = state.document
    val onSaveToDevice = { document?.let { onSaveDocument(it.id) } }

    // Reading: a tap on the page gives it the whole screen, another tap or Back brings the rest back.
    var pageOnlyWanted by rememberSaveable { mutableStateOf(false) }
    val pageOnly = pageOnlyWanted && pages != null
    BackHandler(enabled = pageOnly) { pageOnlyWanted = false }
    if (pageOnly) HideSystemBars()
    if (beside != null) {
        LaunchedEffect(pageOnly) { beside.onFullScreenChange(pageOnly) }
        DisposableEffect(Unit) { onDispose { beside.onFullScreenChange(false) } }
    }

    val find = state.find
    BackHandler(enabled = find != null && !pageOnly, onBack = viewModel::onCloseFind)
    // Turning the phone starts this again, but only a move to another place turns the page.
    val move = find?.moves ?: 0
    var shownMove by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(move) {
        if (move != shownMove) {
            shownMove = move
            find?.current?.let { pagerState.animateScrollToPage(it.page) }
        }
    }

    Scaffold(
        topBar = {
            if (find != null && !pageOnly) {
                SearchTopBar(
                    query = find.query,
                    onQueryChange = { viewModel.onFindQueryChange(it, pagerState.currentPage) },
                    onClose = viewModel::onCloseFind,
                    label = stringResource(R.string.feature_documents_find),
                )
            } else if (!pageOnly) {
                ScanovaTopBar(
                    title = document?.title.orEmpty(),
                    onBack = onBack.takeIf { beside == null },
                    onClose = onBack,
                    actions = {
                        if (pages != null) {
                            IconButton(onClick = viewModel::onOpenFind) {
                                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.feature_documents_find))
                            }
                        }
                        if (document != null) {
                            FavoriteToggle(document.favorite, enabled = !state.isWorking, onToggle = viewModel::onToggleFavorite)
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (find != null && !pageOnly) {
                FindBar(find = find, pageCount = pages?.aspectRatios?.size ?: 0, onStep = viewModel::onFindStep)
            } else if (document != null && !pageOnly) {
                ViewerActionBar(
                    enabled = !state.isWorking,
                    canRetryUpload = document.syncState == SyncState.FAILED,
                    onEdit = {
                        if (state.canEdit) {
                            onEditDocument(document.id, pagerState.currentPage)
                        } else {
                            scope.launch { snackbarHostState.showSnackbar(editUnavailableText) }
                        }
                    },
                    onShare = { onShareDocument(document.id) },
                    onExtractText = { onExtractText(document.id) },
                    onRename = { viewModel.onShowDialog(ViewerDialog.RENAME) },
                    onEditTags = { viewModel.onShowDialog(ViewerDialog.TAGS) },
                    onMoveToFolder = { viewModel.onShowDialog(ViewerDialog.FOLDER) },
                    hasReminder = document.reminder != null,
                    onEditReminder = { viewModel.onShowDialog(ViewerDialog.REMINDER) },
                    hasNote = document.note.isNotEmpty(),
                    onEditNote = { viewModel.onShowDialog(ViewerDialog.NOTE) },
                    onSaveToDevice = { onSaveToDevice() },
                    isPrivate = document.isPrivate,
                    onChangePrivate = {
                        if (document.isPrivate) viewModel.onTakeOutOfPrivate() else viewModel.onShowDialog(ViewerDialog.PRIVATE)
                    },
                    onRetryUpload = viewModel::onRetryUpload,
                    onMoveToTrash = { viewModel.onShowDialog(ViewerDialog.TRASH) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (!pageOnly) WorkingIndicator(state.isWorking)
            DetailsAndPages(
                details = if (document == null || pageOnly || find != null) {
                    null
                } else {
                    {
                        DocumentInfo(
                            document = document,
                            signedIn = state.signedIn,
                            actionError = state.actionError,
                            working = state.isWorking,
                            notificationsOff = state.notificationsOff,
                            extrasActions = ExtrasActions(
                                onEditReminder = { viewModel.onShowDialog(ViewerDialog.REMINDER) },
                                onReminderDone = viewModel::onReminderDone,
                                onAcceptSuggestion = { document.suggestedReminder?.let(setReminder) },
                                onDismissSuggestion = viewModel::onDismissSuggestion,
                                onTurnOnNotifications = notificationAccess.turnOn,
                                onEditNote = { viewModel.onShowDialog(ViewerDialog.NOTE) },
                                onAddContact = { onAddContact(document.id) },
                            ),
                            onRetryUpload = viewModel::onRetryUpload,
                        )
                    }
                },
            ) { modifier ->
                // The desk the pages lie on.
                Column(modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        when (val content = state.content) {
                            ViewerContent.Loading -> LoadingState(message = stringResource(R.string.feature_documents_viewer_loading))
                            is ViewerContent.Failed -> ErrorState(message = content.error.message(), onRetry = viewModel::onRetryLoad)
                            ViewerContent.PreviewUnsupported -> PreviewUnsupported(
                                enabled = !state.isWorking,
                                onShare = { document?.let { onShareDocument(it.id) } },
                                onSaveToDevice = { onSaveToDevice() },
                            )
                            is ViewerContent.Pages -> PagePager(
                                pages = content,
                                pagerState = pagerState,
                                loadPage = viewModel::pageBitmap,
                                loadPageDetail = viewModel::pageDetail,
                                find = find,
                                pageOnly = pageOnly,
                                onTogglePageOnly = { pageOnlyWanted = !pageOnlyWanted },
                            )
                        }
                    }
                    if (pages != null && pages.aspectRatios.size > 1 && !pageOnly && find == null) {
                        ThumbnailStrip(pages = pages, pagerState = pagerState, loadPage = viewModel::pageBitmap)
                    }
                }
            }
        }
    }

    if (document != null) {
        ViewerDialogs(state.dialog, document, state.folders, viewModel, onSetReminder = setReminder, onMoveToPrivate = moveToPrivate)
    }
}

/** Loads a page or thumbnail at a pixel width; the screen passes [ViewerViewModel.pageBitmap]. */
internal typealias PageLoader = suspend (index: Int, widthPx: Int) -> Bitmap?

/** Hides the clock and the navigation buttons while it is on screen; a swipe from the edge shows them for a moment. */
@Composable
internal fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun FavoriteToggle(favorite: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    IconToggleButton(checked = favorite, onCheckedChange = { onToggle() }, enabled = enabled) {
        Icon(
            imageVector = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            // The button itself says whether it is on.
            contentDescription = stringResource(R.string.feature_documents_favorite),
            tint = if (favorite) Accent.AMBER.content(ScanovaThemeInfo.isDark) else LocalContentColor.current,
        )
    }
}

/** A thin bar while an export or edit runs. Its space is kept, so nothing jumps. */
@Composable
private fun WorkingIndicator(working: Boolean) {
    if (working) {
        val description = stringResource(R.string.feature_documents_working)
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(Spacing.xs)
                .semantics {
                    contentDescription = description
                    liveRegion = LiveRegionMode.Polite
                },
        )
    } else {
        Spacer(Modifier.height(Spacing.xs))
    }
}

/** The details above the pages. In a window too low for both, such as a phone on its side, they stand next to each other. */
@Composable
private fun DetailsAndPages(details: (@Composable () -> Unit)?, pages: @Composable (Modifier) -> Unit) {
    if (windowSize().isLow) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (details != null) {
                Column(modifier = Modifier.width(DetailsWidth).verticalScroll(rememberScrollState())) { details() }
            }
            pages(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            details?.invoke()
            pages(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** Date, pages, size and backup state; the tags; the reminder and the note; and anything that needs the user's attention. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentInfo(
    document: Document,
    signedIn: Boolean,
    actionError: AppError?,
    working: Boolean,
    notificationsOff: Boolean,
    extrasActions: ExtrasActions,
    onRetryUpload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(
                text = viewerDetails(document),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            // A refused backup gets its own notice below.
            SyncBadge(syncBadgeKind(document, signedIn, showBackedUp = true).takeIf { it != SyncBadgeKind.Failed })
        }
        if (document.tags.isNotEmpty() || document.folder.isNotEmpty() || document.isPrivate) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (document.isPrivate) PrivateBadge()
                if (document.folder.isNotEmpty()) FolderBadge(document.folder)
                document.tags.forEach { tag -> TagPill(tag) }
            }
        }
        DocumentExtras(document, notificationsOff, enabled = !working, actions = extrasActions)
        if (document.syncState == SyncState.FAILED) {
            BackupFailedNotice(error = document.syncError, enabled = !working, onRetry = onRetryUpload)
        }
        actionError?.let { MessageBanner(text = it.message()) }
    }
}

/** "12 Nov 2026 · 3 pages · 1.2 MB" (the size only when known). */
@Composable
private fun viewerDetails(document: Document): String {
    val context = LocalContext.current
    val date = formatDate(document.capturedAt)
    val pages = pluralStringResource(R.plurals.feature_documents_page_count, document.pageCount, document.pageCount)
    val size = document.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
    return if (size == null) {
        stringResource(R.string.feature_documents_item_details, date, pages)
    } else {
        stringResource(R.string.feature_documents_viewer_details, date, pages, size)
    }
}

/** A tag, read-only; tags are changed from "More". */
@Composable
private fun TagPill(tag: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = tag,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        )
    }
}

@Composable
private fun BackupFailedNotice(error: AppError?, enabled: Boolean, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = raisedCardColor(),
        border = hairline(),
    ) {
        Column(modifier = Modifier.padding(start = Spacing.lg, top = Spacing.md, end = Spacing.sm, bottom = Spacing.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), modifier = Modifier.padding(end = Spacing.sm)) {
                Icon(
                    imageVector = Icons.Rounded.Error,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(Spacing.xl),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        text = stringResource(R.string.feature_documents_backup_failed_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (error != null) {
                        Text(
                            text = error.message(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            QuietButton(
                text = stringResource(R.string.feature_documents_backup_retry),
                onClick = onRetry,
                enabled = enabled,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

/** A document from another device on an Android version that cannot preview it in memory. */
@Composable
private fun PreviewUnsupported(enabled: Boolean, onShare: () -> Unit, onSaveToDevice: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(icon = Icons.Rounded.Description, size = PreviewTileSize)
        Spacer(Modifier.height(Spacing.lg))
        Text(
            text = stringResource(R.string.feature_documents_viewer_preview_unsupported),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = ReadableWidth),
        )
        Spacer(Modifier.height(Spacing.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton(
                text = stringResource(R.string.feature_documents_share),
                onClick = onShare,
                enabled = enabled,
                icon = Icons.Rounded.Share,
            )
            QuietButton(text = stringResource(R.string.feature_documents_save_to_device), onClick = onSaveToDevice, enabled = enabled)
        }
    }
}

@Composable
private fun ViewerDialogs(
    dialog: ViewerDialog?,
    document: Document,
    folders: List<String>,
    viewModel: ViewerViewModel,
    onSetReminder: (Reminder) -> Unit,
    onMoveToPrivate: () -> Unit,
) {
    val cancel = stringResource(DesignR.string.core_designsystem_action_cancel)
    val save = stringResource(DesignR.string.core_designsystem_action_save)
    when (dialog) {
        null -> Unit
        ViewerDialog.RENAME -> {
            var title by rememberSaveable { mutableStateOf(document.title) }
            AlertDialog(
                onDismissRequest = viewModel::onDismissDialog,
                title = { Text(stringResource(R.string.feature_documents_rename_title)) },
                text = {
                    ScanovaTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = stringResource(R.string.feature_documents_rename_label),
                        errorText = if (title.isBlank()) stringResource(R.string.feature_documents_rename_required) else null,
                    )
                },
                confirmButton = {
                    QuietButton(text = save, onClick = { viewModel.onRename(title) }, enabled = title.isNotBlank())
                },
                dismissButton = { QuietButton(text = cancel, onClick = viewModel::onDismissDialog) },
            )
        }
        ViewerDialog.TAGS -> {
            var tags by rememberSaveable { mutableStateOf(document.tags.joinToString(", ")) }
            AlertDialog(
                onDismissRequest = viewModel::onDismissDialog,
                title = { Text(stringResource(R.string.feature_documents_tags_title)) },
                text = {
                    ScanovaTextField(
                        value = tags,
                        onValueChange = { tags = it },
                        label = stringResource(R.string.feature_documents_tags_label),
                        supportingText = stringResource(R.string.feature_documents_tags_hint),
                        singleLine = false,
                    )
                },
                confirmButton = { QuietButton(text = save, onClick = { viewModel.onSetTags(tags) }) },
                dismissButton = { QuietButton(text = cancel, onClick = viewModel::onDismissDialog) },
            )
        }
        ViewerDialog.FOLDER -> FolderDialog(
            folders = folders,
            current = document.folder,
            onChoose = viewModel::onFolderChosen,
            onDismiss = viewModel::onDismissDialog,
        )
        ViewerDialog.NOTE -> NoteDialog(
            note = document.note,
            onSave = viewModel::onSetNote,
            onDismiss = viewModel::onDismissDialog,
        )
        ViewerDialog.REMINDER -> ReminderDialog(
            // A date read on the document saves typing it.
            initial = document.reminder ?: document.suggestedReminder?.takeIf { it.date >= LocalDate.now() },
            isNew = document.reminder == null,
            onSave = onSetReminder,
            onDismiss = viewModel::onDismissDialog,
        )
        ViewerDialog.PRIVATE -> MoveToPrivateDialog(
            count = 1,
            onConfirm = onMoveToPrivate,
            onDismiss = viewModel::onDismissDialog,
        )
        ViewerDialog.TRASH -> AlertDialog(
            onDismissRequest = viewModel::onDismissDialog,
            title = { Text(stringResource(R.string.feature_documents_trash_title)) },
            text = { Text(stringResource(R.string.feature_documents_trash_body, TRASH_RETENTION_DAYS)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_documents_move_to_trash),
                    onClick = viewModel::onMoveToTrash,
                    destructive = true,
                )
            },
            dismissButton = { QuietButton(text = cancel, onClick = viewModel::onDismissDialog) },
        )
    }
}

private val PreviewTileSize = 56.dp

/** The width of the details next to the pages: that of a small phone. */
private val DetailsWidth = 320.dp
