package app.scanova.feature.scan.review

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.scan.R
import app.scanova.feature.scan.session.PhotoGlare
import app.scanova.feature.scan.ui.EditingBar
import app.scanova.feature.scan.ui.LookPanel
import app.scanova.feature.scan.ui.MoreAction
import app.scanova.feature.scan.ui.PageBesideTools
import app.scanova.feature.scan.ui.PageThumbStrip
import app.scanova.feature.scan.ui.StripPage
import app.scanova.feature.scan.ui.ToolButton
import app.scanova.feature.scan.ui.pageActions
import app.scanova.feature.scan.ui.toolsFitBeside

@Composable
internal fun ReviewRoute(
    onAddPage: () -> Unit,
    onAddPhotos: () -> Unit,
    onAdjustPage: (pageId: String) -> Unit,
    onSaved: (documentId: String) -> Unit,
    onDiscarded: () -> Unit,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.savedDocumentId) {
        state.savedDocumentId?.let(onSaved)
    }
    LaunchedEffect(state.discarded) {
        if (state.discarded) onDiscarded()
    }
    val leave = { if (!state.isSaving) viewModel.onDiscardRequested() }
    BackHandler(enabled = !state.isSaving) { if (state.lookOpen) viewModel.onLookToggled() else leave() }
    val adjustPage = { pageId: String ->
        viewModel.onCropOpened(pageId)
        onAdjustPage(pageId)
    }

    val beside = toolsFitBeside()
    val bar: @Composable () -> Unit = { ReviewBar(state, viewModel, onAddPage, adjustPage) }
    Scaffold(
        topBar = {
            ReviewTopBar(
                title = state.title,
                saving = state.isSaving,
                saveProgress = state.saveProgress,
                canSave = state.pages.isNotEmpty(),
                onBack = leave,
                onRename = viewModel::onEditTitle,
                onSave = viewModel::onSave,
            )
        },
        bottomBar = { if (state.pages.isNotEmpty() && !beside) bar() },
    ) { padding ->
        if (state.pages.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.DocumentScanner,
                title = stringResource(R.string.feature_scan_review_empty_title),
                body = stringResource(R.string.feature_scan_review_empty_body),
                actionLabel = stringResource(R.string.feature_scan_review_scan_page),
                actionIcon = Icons.Rounded.CameraAlt,
                onAction = onAddPage,
                modifier = Modifier.padding(padding),
            )
        } else {
            ReviewContent(
                state = state,
                viewModel = viewModel,
                onAddPage = onAddPage,
                onAddPhotos = onAddPhotos,
                onAdjustPage = adjustPage,
                bar = bar.takeIf { beside },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding),
            )
        }
    }

    if (state.editingTitle) {
        TitleDialog(
            initial = state.title,
            missing = state.titleMissing,
            onConfirm = viewModel::onTitleConfirmed,
            onDismiss = viewModel::onTitleDismissed,
        )
    }

    if (state.confirmingDiscard) {
        AlertDialog(
            onDismissRequest = viewModel::onDiscardDismissed,
            title = { Text(stringResource(R.string.feature_scan_review_discard_title)) },
            text = { Text(stringResource(R.string.feature_scan_review_discard_body)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_review_discard_confirm),
                    onClick = viewModel::onDiscardConfirmed,
                    destructive = true,
                )
            },
            dismissButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_review_keep),
                    onClick = viewModel::onDiscardDismissed,
                )
            },
        )
    }

    state.confirmingDeleteId?.let { pageId ->
        val number = state.pages.indexOfFirst { it.id == pageId } + 1
        AlertDialog(
            onDismissRequest = viewModel::onDeleteDismissed,
            title = { Text(stringResource(R.string.feature_scan_review_delete_title, number)) },
            text = { Text(stringResource(R.string.feature_scan_review_delete_body)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_review_delete_confirm),
                    onClick = viewModel::onDeleteConfirmed,
                    destructive = true,
                )
            },
            dismissButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_review_delete_cancel),
                    onClick = viewModel::onDeleteDismissed,
                )
            },
        )
    }
}

/**
 * Back, the document's title (tap to rename) and Save, the screen's one
 * primary action. A progress line runs under it while the PDF is written.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewTopBar(
    title: String,
    saving: Boolean,
    saveProgress: Float,
    canSave: Boolean,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onSave: () -> Unit,
) {
    val progress by animateFloatAsState(saveProgress, Motion.quick(), label = "saveProgress")
    val renameDescription = stringResource(R.string.feature_scan_review_rename_description, title)
    Column {
        TopAppBar(
            title = {
                Row(
                    modifier = Modifier
                        .clickable(enabled = !saving, role = Role.Button, onClick = onRename)
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = renameDescription },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .semantics { heading() },
                    )
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack, enabled = !saving) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.feature_scan_review_discard_description),
                    )
                }
            },
            actions = {
                PrimaryButton(
                    text = stringResource(if (saving) R.string.feature_scan_review_saving else R.string.feature_scan_review_save),
                    onClick = onSave,
                    loading = saving,
                    enabled = canSave,
                    icon = Icons.Rounded.Save,
                    modifier = Modifier.padding(end = Spacing.sm),
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        AnimatedVisibility(visible = saving, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** [bar]: the tools' own place in the panel beside the page; null when they are the bar under everything. */
@Composable
private fun ReviewContent(
    state: ReviewUiState,
    viewModel: ReviewViewModel,
    onAddPage: () -> Unit,
    onAddPhotos: () -> Unit,
    onAdjustPage: (pageId: String) -> Unit,
    bar: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val editable = !state.isSaving
    val page: @Composable (Modifier) -> Unit = {
        ReviewPager(
            state = state,
            onPageSelected = viewModel::onPageSelected,
            onPreviewNeeded = viewModel::onPreviewNeeded,
            modifier = it,
        )
    }
    val strip: @Composable () -> Unit = {
        PageThumbStrip(
            pages = state.pages.map { StripPage(it.id, it.thumbnail, it.processing) },
            selectedIndex = state.selectedIndex,
            enabled = editable,
            onSelect = viewModel::onPageSelected,
            onMove = viewModel::onMovePage,
            onAddPage = onAddPage,
            onAddPhotos = onAddPhotos,
            modifier = Modifier.padding(vertical = Spacing.xs),
        )
    }
    if (bar != null) {
        PageBesideTools(page = page, modifier = modifier, tabs = bar, strip = strip) {
            ReviewNotes(state, viewModel, onAddPage, onAdjustPage)
            ReviewLook(state, viewModel)
        }
    } else {
        Column(modifier = modifier) {
            ReviewNotes(state, viewModel, onAddPage, onAdjustPage)
            page(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
            )
            // The open filters take the place of the other pages, so the page itself stays large.
            if (!state.lookOpen) strip()
            ReviewLook(state, viewModel)
        }
    }
}

/** What the user should know about the scan or the selected page. */
@Composable
private fun ReviewNotes(
    state: ReviewUiState,
    viewModel: ReviewViewModel,
    onAddPage: () -> Unit,
    onAdjustPage: (pageId: String) -> Unit,
) {
    val selected = state.selected ?: return
    val number = state.selectedIndex + 1
    val editable = !state.isSaving
    Column {
        AnimatedVisibility(
            visible = state.problem != null,
            enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
            exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
        ) {
            MessageBanner(
                text = stringResource(
                    when (state.problem) {
                        ReviewProblem.PAGES_FAILED -> R.string.feature_scan_review_pages_failed
                        ReviewProblem.FLATTEN_FAILED -> R.string.feature_scan_flatten_failed
                        ReviewProblem.CLEANUP_FAILED -> R.string.feature_scan_cleanup_failed
                        else -> R.string.feature_scan_review_save_failed
                    },
                ),
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
        }
        // The pages' own note: shown while the selected page still has its untrimmed photo.
        AnimatedVisibility(
            visible = selected.edgesNotFound,
            enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
            exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
        ) {
            EdgesNotFoundHint(
                pageNumber = number,
                enabled = editable,
                onCrop = { onAdjustPage(selected.id) },
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
        }
        // Glare in the selected page's photo: the print under it is lost, so offer another photo.
        AnimatedVisibility(
            visible = selected.glareNote,
            enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
            exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
        ) {
            GlareHint(
                pageNumber = number,
                flash = selected.glare == PhotoGlare.FLASH,
                enabled = editable,
                onRetake = {
                    viewModel.onRetakePage(selected.id)
                    onAddPage()
                },
                onKeep = { viewModel.onGlareKept(selected.id) },
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
        }
    }
}

/** The tools used all the time, for the selected page; the rest is under "More". */
@Composable
private fun ReviewBar(state: ReviewUiState, viewModel: ReviewViewModel, onAddPage: () -> Unit, onAdjustPage: (pageId: String) -> Unit) {
    val selected = state.selected ?: return
    val number = state.selectedIndex + 1
    val enabled = !state.isSaving
    EditingBar(
        enabled = enabled,
        more = buildList {
            if (selected.canFlatten) {
                add(
                    MoreAction(
                        label = stringResource(R.string.feature_scan_flatten_description, number),
                        icon = Icons.Rounded.Straighten,
                        checked = selected.flattened,
                        onClick = viewModel::onFlattenToggled,
                    ),
                )
            }
            addAll(
                pageActions(
                    number = number,
                    total = state.pages.size,
                    onTurnLeft = { viewModel.onRotate(-1) },
                    onMove = { viewModel.onMovePage(selected.id, it) },
                    onLookToAll = viewModel::onApplyLookToAll,
                    onDelete = { viewModel.onDeleteRequested(selected.id) },
                ),
            )
        },
    ) {
        ToolButton(
            icon = Icons.Rounded.PhotoFilter,
            label = stringResource(R.string.feature_scan_look_filters),
            description = stringResource(R.string.feature_scan_look_filters),
            enabled = enabled,
            open = state.lookOpen,
            onClick = viewModel::onLookToggled,
        )
        ToolButton(
            icon = Icons.Rounded.Crop,
            label = stringResource(R.string.feature_scan_tool_crop),
            description = stringResource(R.string.feature_scan_review_adjust, number),
            enabled = enabled,
            onClick = { onAdjustPage(selected.id) },
        )
        ToolButton(
            icon = Icons.AutoMirrored.Rounded.RotateRight,
            label = stringResource(R.string.feature_scan_tool_turn),
            description = stringResource(R.string.feature_scan_rotate_right_description, number),
            enabled = enabled,
            onClick = { viewModel.onRotate(1) },
        )
        ToolButton(
            icon = Icons.Rounded.CameraAlt,
            label = stringResource(R.string.feature_scan_review_tool_retake),
            description = stringResource(R.string.feature_scan_review_retake, number),
            enabled = enabled,
            onClick = {
                viewModel.onRetakePage(selected.id)
                onAddPage()
            },
        )
    }
}

/** The filters of the selected page, while they are open. */
@Composable
private fun ReviewLook(state: ReviewUiState, viewModel: ReviewViewModel) {
    val selected = state.selected ?: return
    AnimatedVisibility(
        visible = state.lookOpen,
        enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
        exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
    ) {
        LookPanel(
            look = selected.look,
            thumbnails = state.live.thumbnails.takeIf { state.live.layers?.pageId == selected.id }.orEmpty(),
            mode = state.lookMode,
            enabled = !state.isSaving,
            cleanupAvailable = state.cleanupAvailable,
            onModeChange = viewModel::onLookModeChange,
            onFilterSelected = viewModel::onFilterSelected,
            onLookChange = viewModel::onLookChange,
            onLookChangeFinished = viewModel::onLookChangeFinished,
        )
    }
}

@Composable
private fun TitleDialog(initial: String, missing: Boolean, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = androidx.compose.runtime.remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feature_scan_review_rename_title)) },
        text = {
            ScanovaTextField(
                value = text,
                onValueChange = { text = it },
                label = stringResource(R.string.feature_scan_review_title_label),
                errorText = if (missing) stringResource(R.string.feature_scan_review_title_required) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onConfirm(text) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        confirmButton = { QuietButton(text = stringResource(R.string.feature_scan_review_rename_confirm), onClick = { onConfirm(text) }) },
        dismissButton = { QuietButton(text = stringResource(R.string.feature_scan_review_rename_cancel), onClick = onDismiss) },
    )
}
