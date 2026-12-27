package app.scanova.feature.documents.files

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.common.result.AppError
import app.scanova.core.data.settings.LibraryLayout
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.owner.rememberOwnerRequest
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.beside.BesideList
import app.scanova.feature.documents.common.DocumentGridItem
import app.scanova.feature.documents.common.DocumentListItem
import app.scanova.feature.documents.common.EmptyLibrary
import app.scanova.feature.documents.common.FolderDialog
import app.scanova.feature.documents.common.GridCellMinWidth
import app.scanova.feature.documents.common.GridSkeleton
import app.scanova.feature.documents.common.ItemSelection
import app.scanova.feature.documents.common.ItemSpacing
import app.scanova.feature.documents.common.ListPadding
import app.scanova.feature.documents.common.ListSkeleton
import app.scanova.feature.documents.common.NoResults
import app.scanova.feature.documents.common.SearchTopBar
import app.scanova.feature.documents.common.deletionBodyRes
import app.scanova.feature.documents.common.rememberEntranceWindow
import app.scanova.feature.documents.common.staggeredEntrance
import app.scanova.feature.documents.privacy.MoveToPrivateDialog
import app.scanova.feature.documents.privacy.PrivateLocked
import kotlinx.coroutines.launch

/** What the top of the Files tab shows. */
private enum class FilesBar { TITLE, SEARCH, SELECTION }

@OptIn(ExperimentalMaterial3Api::class) // Pull-to-refresh with an on/off switch.
@Composable
internal fun FilesRoute(
    onScan: () -> Unit,
    onImport: () -> Unit,
    beside: BesideList,
    onEmptyLibraryChange: (Boolean) -> Unit,
    onShareDocuments: (List<String>) -> Unit,
    onShowShared: () -> Unit,
    onSaveDocuments: (List<String>) -> Unit = {},
    viewModel: FilesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    val searching = searchOpen || state.query.isNotEmpty()
    val closeSearch = {
        searchOpen = false
        viewModel.onQueryChange("")
    }
    val scope = rememberCoroutineScope()
    // Kept here, so the scroll position survives loading, searching and selecting.
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val askOwner = rememberOwnerRequest(stringResource(R.string.feature_documents_private_unlock_prompt))
    val unlock = { askOwner(viewModel::onOwnerConfirmed) }
    val askOwnerToMove = rememberOwnerRequest(stringResource(R.string.feature_documents_private_move))
    val openView = { view: LibraryView ->
        viewModel.onViewChange(view)
        if (view == LibraryView.Private && !state.privateIsOpen) unlock()
        // Another part of the library starts at its top.
        scope.launch {
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
        }
        Unit
    }
    val currentOnEmptyLibraryChange by rememberUpdatedState(onEmptyLibraryChange)
    LaunchedEffect(state.isEmptyLibrary) { currentOnEmptyLibraryChange(state.isEmptyLibrary) }

    // Back closes the selection, then the document next to the list, the search and the folder,
    // and then leaves the tab: whichever is on and comes last here is asked first.
    BackHandler(enabled = state.view != LibraryView.All) { openView(LibraryView.All) }
    BackHandler(enabled = searching, onBack = closeSearch)
    BackHandler(enabled = beside.openDocumentId != null, onBack = beside.onClose)
    BackHandler(enabled = state.selectionMode, onBack = viewModel::onClearSelection)

    val snackbarHostState = remember { SnackbarHostState() }
    val messageText = when (val message = state.message) {
        null -> null
        is FilesMessage.RefreshFailed -> message.error.message()
        is FilesMessage.ActionFailed ->
            pluralStringResource(R.plurals.feature_documents_action_failed, message.count, message.count)
        is FilesMessage.MovedToTrash ->
            pluralStringResource(R.plurals.feature_documents_trashed, message.ids.size, message.ids.size)
        is FilesMessage.Restored ->
            pluralStringResource(R.plurals.feature_documents_restored, message.count, message.count)
        is FilesMessage.Moved -> if (message.folder.isEmpty()) {
            pluralStringResource(R.plurals.feature_documents_moved_out, message.count, message.count)
        } else {
            pluralStringResource(R.plurals.feature_documents_moved, message.count, message.count, message.folder)
        }
        is FilesMessage.Renamed -> pluralStringResource(R.plurals.feature_documents_renamed, message.count, message.count)
        FilesMessage.TagsSaved -> stringResource(R.string.feature_documents_tags_saved)
        is FilesMessage.MovedToPrivate ->
            pluralStringResource(R.plurals.feature_documents_private_moved_in, message.count, message.count)
        is FilesMessage.TakenOutOfPrivate ->
            pluralStringResource(R.plurals.feature_documents_private_moved_out, message.count, message.count)
    }
    val undo = stringResource(R.string.feature_documents_undo)
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val trashed = (message as? FilesMessage.MovedToTrash)?.ids
        val result = snackbarHostState.showSnackbar(
            message = messageText.orEmpty(),
            actionLabel = undo.takeIf { trashed != null },
            duration = if (trashed != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        // Only once it was seen: clearing the message restarts this effect, which takes the snackbar away.
        viewModel.onMessageShown(message)
        if (trashed != null && result == SnackbarResult.ActionPerformed) viewModel.onUndoTrash(trashed)
    }

    val bar = when {
        state.selectionMode -> FilesBar.SELECTION
        searching -> FilesBar.SEARCH
        else -> FilesBar.TITLE
    }
    Scaffold(
        topBar = {
            AnimatedContent(
                targetState = bar,
                transitionSpec = { fadeIn(Motion.quick()) togetherWith fadeOut(Motion.quick()) },
                label = "filesBar",
            ) { mode ->
                when (mode) {
                    FilesBar.TITLE -> FilesTitleBar(
                        showDocumentActions = !state.loadFailed && !state.isEmptyLibrary && !state.isLocked,
                        // Nothing in the trash is searched for: it is a short list on its way out.
                        showSearch = !state.inTrash,
                        layout = state.layout,
                        onOpenSearch = { searchOpen = true },
                        onToggleLayout = viewModel::onToggleLayout,
                        onShowShared = onShowShared.takeIf { state.hasSharing },
                        onLockPrivate = {
                            // Otherwise the document next to the list would ask to be unlocked at once.
                            beside.onClose()
                            viewModel.onLockPrivate()
                        }.takeIf { state.view == LibraryView.Private && !state.isLocked },
                    )
                    FilesBar.SEARCH -> SearchTopBar(
                        query = state.query,
                        onQueryChange = viewModel::onQueryChange,
                        onClose = closeSearch,
                    )
                    FilesBar.SELECTION -> SelectionBar(
                        count = state.selectedIds.size,
                        allSelected = state.allSelected,
                        allFavorites = state.selectedDocuments.all { it.favorite },
                        enabled = !state.isWorking,
                        onClose = viewModel::onClearSelection,
                        onToggleSelectAll = viewModel::onToggleSelectAll,
                        actions = if (state.inTrash) {
                            null
                        } else {
                            SelectionActions(
                                onShare = { onShareDocuments(viewModel.takeSelectionForSharing()) },
                                onMoveToTrash = viewModel::onMoveToTrash,
                                onMoveToFolder = { viewModel.onShowDialog(SelectionDialog.FOLDER) },
                                onEditTags = { viewModel.onShowDialog(SelectionDialog.TAGS) },
                                onRename = { viewModel.onShowDialog(SelectionDialog.RENAME) },
                                onToggleFavorite = viewModel::onToggleFavorite,
                                onSaveToDevice = { onSaveDocuments(viewModel.takeSelectionForSharing()) },
                                onChangePrivate = {
                                    if (state.view == LibraryView.Private) {
                                        viewModel.onTakeOutOfPrivate()
                                    } else {
                                        viewModel.onShowDialog(SelectionDialog.PRIVATE)
                                    }
                                },
                                inPrivate = state.view == LibraryView.Private,
                            )
                        },
                    )
                }
            }
        },
        bottomBar = {
            if (state.inTrash && state.selectionMode) {
                TrashSelectionBar(
                    enabled = !state.isWorking,
                    onRestore = viewModel::onRestore,
                    onDeleteForever = viewModel::onDeleteRequested,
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
            if (state.showViews) {
                LibraryChips(
                    view = state.view,
                    folders = state.folders,
                    hasReminders = state.hasReminders,
                    privateIsOpen = state.privateIsOpen,
                    enabled = !state.selectionMode,
                    onViewChange = openView,
                )
            }
            val filtering = state.filter.isActive && !state.inTrash && !state.isLocked
            // An empty list keeps its header while it is filtered: that is where the filter is.
            if (!state.isLoading && !state.loadFailed && (state.documents.isNotEmpty() || filtering)) {
                ListHeader(count = state.documents.size) {
                    if (state.inTrash) {
                        QuietButton(
                            text = stringResource(R.string.feature_documents_trash_empty),
                            onClick = viewModel::onEmptyTrashRequested,
                            enabled = !state.selectionMode && !state.isWorking,
                            destructive = true,
                        )
                    } else {
                        FilterButton(active = filtering, enabled = !state.selectionMode, onClick = { filterOpen = true })
                        // Reminders are in the order of their days.
                        if (state.view != LibraryView.Reminders) {
                            SortMenu(sort = state.sort, enabled = !state.selectionMode, onSortChange = viewModel::onSortChange)
                        }
                    }
                }
                if (filtering) {
                    ActiveFilters(
                        filter = state.filter,
                        enabled = !state.selectionMode,
                        onChange = viewModel::onFilterChange,
                        modifier = Modifier.padding(horizontal = Spacing.lg),
                    )
                }
            }
            if (state.inTrash && state.hiddenInTrash > 0) {
                HiddenInTrash(count = state.hiddenInTrash, enabled = !state.selectionMode, onShow = unlock)
            }
            // Pulling fetches changes from the account; without one there is nothing to fetch. The
            // same Box either way, so turning pulling off (a selection opens) never resets the list.
            val refreshState = rememberPullToRefreshState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pullToRefresh(
                        isRefreshing = state.isRefreshing,
                        state = refreshState,
                        enabled = state.signedIn && !state.selectionMode,
                        onRefresh = viewModel::onRefresh,
                    ),
            ) {
                FilesContent(
                    state = state,
                    viewModel = viewModel,
                    listState = listState,
                    gridState = gridState,
                    onScan = onScan,
                    onImport = onImport,
                    openDocumentId = beside.openDocumentId,
                    onOpenDocument = { id -> beside.onOpen(id, state.query.trim()) },
                    onClearSearch = { viewModel.onQueryChange("") },
                    onShowAll = { openView(LibraryView.All) },
                    onClearFilter = { viewModel.onFilterChange(DocumentFilter()) },
                    onUnlock = unlock,
                )
                // Over the list rather than above it, so nothing jumps while documents are changed.
                if (state.isWorking) {
                    LinearProgressIndicator(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                    )
                }
                if (state.signedIn) {
                    PullToRefreshDefaults.Indicator(
                        state = refreshState,
                        isRefreshing = state.isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }

    if (state.confirmingDelete.isNotEmpty()) {
        DeleteDialog(
            count = state.confirmingDelete.size,
            reachesBackup = deletionReachesBackup(state.documents.filter { it.id in state.confirmingDelete }, state.signedIn),
            onConfirm = viewModel::onDeleteConfirmed,
            onDismiss = viewModel::onDeleteDismissed,
        )
    }
    when (state.dialog) {
        null -> Unit
        SelectionDialog.FOLDER -> FolderDialog(
            folders = state.folders,
            // Marked only when all picked documents are in the same place.
            current = state.selectedDocuments.map { it.folder }.distinct().singleOrNull(),
            onChoose = viewModel::onFolderChosen,
            onDismiss = viewModel::onDismissDialog,
        )
        SelectionDialog.TAGS -> TagSeveralDialog(
            documents = state.selectedDocuments,
            onSave = viewModel::onTagsChanged,
            onDismiss = viewModel::onDismissDialog,
        )
        SelectionDialog.RENAME -> RenameSeveralDialog(
            documents = state.selectedDocuments,
            onSave = viewModel::onRename,
            onDismiss = viewModel::onDismissDialog,
        )
        SelectionDialog.PRIVATE -> MoveToPrivateDialog(
            count = state.selectedIds.size,
            // Asks for the owner as well: whoever cannot open the folder must not put anything in it.
            onConfirm = { if (state.privateIsOpen) viewModel.onMoveToPrivate() else askOwnerToMove(viewModel::onMoveToPrivate) },
            onDismiss = viewModel::onDismissDialog,
        )
    }
    if (filterOpen && !state.isLocked) {
        FilterSheet(
            filter = state.filter,
            tags = state.tagsInUse,
            matchCount = state.documents.size,
            onChange = viewModel::onFilterChange,
            onDismiss = { filterOpen = false },
        )
    }
}

@Composable
private fun FilesContent(
    state: FilesUiState,
    viewModel: FilesViewModel,
    listState: LazyListState,
    gridState: LazyGridState,
    onScan: () -> Unit,
    onImport: () -> Unit,
    openDocumentId: String?,
    onOpenDocument: (String) -> Unit,
    onClearSearch: () -> Unit,
    onShowAll: () -> Unit,
    onClearFilter: () -> Unit,
    onUnlock: () -> Unit,
) {
    when {
        state.isLoading -> if (state.layout == LibraryLayout.LIST) {
            ListSkeleton(rows = SKELETON_ROWS, modifier = Modifier.padding(ListPadding))
        } else {
            GridSkeleton(rows = SKELETON_ROWS / 2, modifier = Modifier.padding(ListPadding))
        }
        state.loadFailed -> ErrorState(message = AppError.LocalStorage.message(), onRetry = viewModel::onRetryLoad)
        state.isLocked -> PrivateLocked(onUnlock = onUnlock)
        state.isEmptyLibrary -> BoxWithConstraints(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight),
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyLibrary(signedIn = state.signedIn, onScan = onScan, onImport = onImport, modifier = Modifier.fillMaxWidth())
            }
        }
        state.documents.isEmpty() && state.filter.isActive && !state.inTrash -> EmptyState(
            icon = Icons.Rounded.FilterListOff,
            title = stringResource(R.string.feature_documents_filter_empty_title),
            body = stringResource(R.string.feature_documents_filter_empty_body),
            actionLabel = stringResource(R.string.feature_documents_filter_clear),
            onAction = onClearFilter,
        )
        state.documents.isEmpty() && state.query.isBlank() ->
            EmptyView(state.view, hidesPrivate = state.hiddenInTrash > 0, onShowAll = onShowAll)
        state.documents.isEmpty() -> NoResults(onClearSearch = onClearSearch)
        else -> DocumentCollection(
            state = state,
            viewModel = viewModel,
            listState = listState,
            gridState = gridState,
            openDocumentId = openDocumentId,
            onOpenDocument = onOpenDocument,
        )
    }
}

/**
 * What an empty favourites list, reminders list, folder, private folder or trash says; always
 * with a way on.
 *
 * @param hidesPrivate the trash does hold something, but only what is private
 */
@Composable
private fun EmptyView(view: LibraryView, hidesPrivate: Boolean, onShowAll: () -> Unit) {
    val (title, body) = when (view) {
        LibraryView.Trash -> {
            val title = if (hidesPrivate) {
                R.string.feature_documents_trash_nothing_else_title
            } else {
                R.string.feature_documents_trash_empty_title
            }
            title to R.string.feature_documents_trash_empty_body
        }
        LibraryView.Favorites -> R.string.feature_documents_favorites_empty_title to R.string.feature_documents_favorites_empty_body
        LibraryView.Reminders -> R.string.feature_documents_reminders_empty_title to R.string.feature_documents_reminders_empty_body
        LibraryView.Private -> R.string.feature_documents_private_empty_title to R.string.feature_documents_private_empty_body
        is LibraryView.Folder, LibraryView.All ->
            R.string.feature_documents_folder_empty_title to R.string.feature_documents_folder_empty_body
    }
    EmptyState(
        icon = when (view) {
            LibraryView.Trash -> Icons.Rounded.Delete
            LibraryView.Favorites -> Icons.Rounded.Star
            LibraryView.Reminders -> Icons.Rounded.Notifications
            LibraryView.Private -> Icons.Rounded.Lock
            is LibraryView.Folder, LibraryView.All -> Icons.Rounded.Folder
        },
        title = stringResource(title),
        body = stringResource(body),
        actionLabel = stringResource(R.string.feature_documents_show_all),
        onAction = onShowAll,
    )
}

/**
 * The documents, as rows or as a grid. In a selection, a tap picks instead of opening;
 * so it does in the trash, where a document has to be restored before it can be opened.
 */
@Composable
private fun DocumentCollection(
    state: FilesUiState,
    viewModel: FilesViewModel,
    listState: LazyListState,
    gridState: LazyGridState,
    openDocumentId: String?,
    onOpenDocument: (String) -> Unit,
) {
    val entrance = rememberEntranceWindow()
    val selectionOf = { id: String ->
        when {
            !state.selectionMode -> ItemSelection.NONE
            id in state.selectedIds -> ItemSelection.SELECTED
            else -> ItemSelection.UNSELECTED
        }
    }
    val onClick = { id: String -> if (state.selectionMode || state.inTrash) viewModel.onToggleSelection(id) else onOpenDocument(id) }
    if (state.layout == LibraryLayout.LIST) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = ListPadding,
            verticalArrangement = Arrangement.spacedBy(ItemSpacing),
        ) {
            itemsIndexed(state.documents, key = { _, document -> document.id }, contentType = { _, _ -> DOCUMENT_TYPE }) { index, document ->
                DocumentListItem(
                    document = document,
                    signedIn = state.signedIn,
                    loadCover = viewModel::cover,
                    onClick = { onClick(document.id) },
                    onLongClick = { viewModel.onToggleSelection(document.id) },
                    selection = selectionOf(document.id),
                    showFolder = state.view !is LibraryView.Folder,
                    showPrivate = state.view != LibraryView.Private,
                    open = document.id == openDocumentId,
                    modifier = Modifier
                        .animateItem(fadeInSpec = Motion.enter(), placementSpec = Motion.enter(), fadeOutSpec = Motion.exit())
                        .staggeredEntrance(index, entrance),
                )
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = GridCellMinWidth),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = ListPadding,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            itemsIndexed(state.documents, key = { _, document -> document.id }, contentType = { _, _ -> DOCUMENT_TYPE }) { index, document ->
                DocumentGridItem(
                    document = document,
                    signedIn = state.signedIn,
                    loadCover = viewModel::cover,
                    onClick = { onClick(document.id) },
                    onLongClick = { viewModel.onToggleSelection(document.id) },
                    selection = selectionOf(document.id),
                    open = document.id == openDocumentId,
                    modifier = Modifier
                        .animateItem(fadeInSpec = Motion.enter(), placementSpec = Motion.enter(), fadeOutSpec = Motion.exit())
                        .staggeredEntrance(index, entrance),
                )
            }
        }
    }
}

@Composable
private fun FilesTitleBar(
    showDocumentActions: Boolean,
    showSearch: Boolean,
    layout: LibraryLayout,
    onOpenSearch: () -> Unit,
    onToggleLayout: () -> Unit,
    onShowShared: (() -> Unit)?,
    onLockPrivate: (() -> Unit)?,
) {
    ScanovaTopBar(
        title = stringResource(R.string.feature_documents_files_title),
        actions = {
            if (onLockPrivate != null) {
                IconButton(onClick = onLockPrivate) {
                    Icon(Icons.Rounded.Lock, contentDescription = stringResource(R.string.feature_documents_private_lock))
                }
            }
            // Also with an empty library: other people's folders are not in it.
            if (onShowShared != null) {
                IconButton(onClick = onShowShared) {
                    Icon(Icons.Rounded.Group, contentDescription = stringResource(R.string.feature_documents_shared))
                }
            }
            // Search and layout only mean something once there is a document.
            if (showDocumentActions) {
                if (showSearch) {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.feature_documents_search_label))
                    }
                }
                IconButton(onClick = onToggleLayout) {
                    if (layout == LibraryLayout.LIST) {
                        Icon(Icons.Rounded.GridView, contentDescription = stringResource(R.string.feature_documents_show_grid))
                    } else {
                        Icon(
                            Icons.AutoMirrored.Rounded.ViewList,
                            contentDescription = stringResource(R.string.feature_documents_show_list),
                        )
                    }
                }
            }
        },
    )
}

/** "12 documents" above the list, and what can be done with the whole of it. */
@Composable
private fun ListHeader(count: Int, action: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg + Spacing.xs, end = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = pluralStringResource(R.plurals.feature_documents_files_count, count, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        action()
    }
}

/** Private documents are in the trash too: how many, and the way to them. */
@Composable
private fun HiddenInTrash(count: Int, enabled: Boolean, onShow: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg + Spacing.xs, end = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(SortIconSize),
        )
        Text(
            text = pluralStringResource(R.plurals.feature_documents_trash_private, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        QuietButton(text = stringResource(R.string.feature_documents_trash_private_show), onClick = onShow, enabled = enabled)
    }
}

/** Opens the filter; filled in while one is on, and says so. */
@Composable
private fun FilterButton(active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(if (active) R.string.feature_documents_filter_on else R.string.feature_documents_filter)
    val icon = @Composable { Icon(Icons.Rounded.FilterList, contentDescription = description) }
    if (active) {
        FilledTonalIconButton(onClick = onClick, enabled = enabled, content = icon)
    } else {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            content = icon,
        )
    }
}

@Composable
private fun SortMenu(sort: DocumentSort, enabled: Boolean, onSortChange: (DocumentSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = stringResource(sort.labelRes())
    val description = stringResource(R.string.feature_documents_sort_description, current)
    Box {
        TextButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier
                .heightIn(min = MinTouchTarget)
                .semantics(mergeDescendants = true) { contentDescription = description },
        ) {
            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(SortIconSize))
            Spacer(Modifier.size(Spacing.sm))
            Text(current)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DocumentSort.entries.forEach { option ->
                val chosen = option == sort
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelRes())) },
                    onClick = {
                        expanded = false
                        onSortChange(option)
                    },
                    trailingIcon = if (chosen) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { selected = chosen },
                )
            }
        }
    }
}

private fun DocumentSort.labelRes(): Int = when (this) {
    DocumentSort.NEWEST -> R.string.feature_documents_sort_newest
    DocumentSort.OLDEST -> R.string.feature_documents_sort_oldest
    DocumentSort.NAME -> R.string.feature_documents_sort_name
    DocumentSort.SIZE -> R.string.feature_documents_sort_size
}

@Composable
private fun DeleteDialog(count: Int, reachesBackup: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(DeleteForeverIcon, contentDescription = null) },
        title = { Text(pluralStringResource(R.plurals.feature_documents_delete_many_title, count, count)) },
        text = {
            Text(pluralStringResource(deletionBodyRes(reachesBackup), count))
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_delete_forever),
                onClick = onConfirm,
                destructive = true,
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

private const val DOCUMENT_TYPE = "document"
private const val SKELETON_ROWS = 6
private val SortIconSize = 18.dp
