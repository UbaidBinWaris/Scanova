package app.scanova.feature.scan.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.ButtonRow
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.scan.R
import app.scanova.feature.scan.imaging.PageFlattener
import app.scanova.feature.scan.render.look
import app.scanova.feature.scan.ui.CropCanvas
import app.scanova.feature.scan.ui.EditingBar
import app.scanova.feature.scan.ui.LookPanel
import app.scanova.feature.scan.ui.MoreAction
import app.scanova.feature.scan.ui.PageBesideTools
import app.scanova.feature.scan.ui.PageThumbStrip
import app.scanova.feature.scan.ui.StripPage
import app.scanova.feature.scan.ui.ToolButton
import app.scanova.feature.scan.ui.pageActions
import app.scanova.feature.scan.ui.toolsFitBeside
import kotlinx.coroutines.delay

/**
 * The page editor for a saved document: the page, and one row of tools. Filters
 * and markup open a panel between the two; what is needed less often is under
 * "More". Nothing changes in the document until Done; Cancel with changes asks first.
 *
 * @param onDone called when the editor closes, saved or not.
 */
@Composable
internal fun EditorRoute(onDone: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) {
        if (state.done) onDone()
    }
    val cropping = state.crop != null
    BackHandler(enabled = !state.saving && !state.done) {
        if (state.panel != null && state.placing == null && !cropping) viewModel.onPanelClosed() else viewModel.onCancel()
    }
    // Why the page cannot be cropped, for a moment after "Crop" was tapped.
    var cropRefusal by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(cropRefusal) {
        if (cropRefusal != null) {
            delay(PROBLEM_VISIBLE_MILLIS)
            cropRefusal = null
        }
    }

    val beside = toolsFitBeside()
    val bar: @Composable () -> Unit = { EditorBar(state, viewModel, onCropRefused = { cropRefusal = it }) }
    val cropButtons: @Composable (Modifier) -> Unit = {
        CropButtons(
            detecting = state.crop?.detecting == true,
            onAutoDetect = viewModel::onCropAutoDetect,
            onWholePage = viewModel::onCropWholePage,
            modifier = it,
        )
    }
    Scaffold(
        topBar = {
            EditorTopBar(
                title = stringResource(if (cropping) R.string.feature_scan_crop_title else R.string.feature_scan_editor_title),
                saving = state.saving || state.finishing,
                saveProgress = state.saveProgress,
                cropping = cropping,
                enabled = !state.loading && state.pages.isNotEmpty(),
                onBack = viewModel::onCancel,
                onDone = when {
                    cropping -> viewModel::onCropApply
                    // Placing it, or not, comes first: that has buttons of its own.
                    state.placing != null -> null
                    else -> viewModel::onDone
                },
                history = {
                    if (state.panel == EditorPanel.MARKUP && state.placing == null && !cropping && !state.saving) {
                        IconButton(onClick = viewModel::onUndo, enabled = state.canUndo) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.feature_scan_markup_undo))
                        }
                        IconButton(onClick = viewModel::onRedo, enabled = state.canRedo) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.feature_scan_markup_redo))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!state.loading && state.pages.isNotEmpty() && !beside) {
                if (cropping) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        cropButtons(
                            Modifier
                                .navigationBarsPadding()
                                .padding(Spacing.lg),
                        )
                    }
                } else if (state.placing == null) {
                    bar()
                }
            }
        },
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
        when {
            state.loading -> LoadingState(modifier = modifier, message = stringResource(R.string.feature_scan_editor_loading))
            state.pages.isEmpty() -> ErrorState(
                message = stringResource(R.string.feature_scan_editor_load_failed),
                retryLabel = stringResource(R.string.feature_scan_crop_go_back),
                onRetry = onDone,
                modifier = modifier,
            )
            cropping -> CropContent(state = state, viewModel = viewModel, buttons = cropButtons.takeIf { beside }, modifier = modifier)
            else -> EditorContent(state = state, viewModel = viewModel, cropRefusal = cropRefusal, bar = bar.takeIf { beside }, modifier = modifier)
        }
    }

    if (state.confirmingDiscard) {
        AlertDialog(
            onDismissRequest = viewModel::onDiscardDismissed,
            title = { Text(stringResource(R.string.feature_scan_editor_discard_title)) },
            text = { Text(stringResource(R.string.feature_scan_editor_discard_body)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_editor_discard_confirm),
                    onClick = viewModel::onDiscardConfirmed,
                    destructive = true,
                )
            },
            dismissButton = {
                QuietButton(text = stringResource(R.string.feature_scan_editor_keep_editing), onClick = viewModel::onDiscardDismissed)
            },
        )
    }

    if (state.signing) {
        SignaturePadDialog(
            keepInitially = true,
            onUse = viewModel::onSignatureDrawn,
            onDismiss = viewModel::onSignaturePadDismissed,
        )
    }
    if (state.writing) {
        WriteTextDialog(
            initial = (state.placing?.content as? PlacedContent.Written)?.text.orEmpty(),
            onText = viewModel::onTextWritten,
            onDismiss = viewModel::onWriteDismissed,
        )
    }

    state.confirmingDeleteId?.let { pageId ->
        val number = state.pages.indexOfFirst { it.id == pageId } + 1
        AlertDialog(
            onDismissRequest = viewModel::onDeleteDismissed,
            title = { Text(stringResource(R.string.feature_scan_review_delete_title, number)) },
            text = { Text(stringResource(R.string.feature_scan_editor_delete_body)) },
            confirmButton = {
                QuietButton(
                    text = stringResource(R.string.feature_scan_review_delete_confirm),
                    onClick = viewModel::onDeleteConfirmed,
                    destructive = true,
                )
            },
            dismissButton = {
                QuietButton(text = stringResource(R.string.feature_scan_review_delete_cancel), onClick = viewModel::onDeleteDismissed)
            },
        )
    }
}

@Composable
private fun EditorTopBar(
    title: String,
    saving: Boolean,
    saveProgress: Float,
    cropping: Boolean,
    enabled: Boolean,
    onBack: () -> Unit,
    onDone: (() -> Unit)?,
    history: @Composable () -> Unit,
) {
    val progress by animateFloatAsState(saveProgress, Motion.quick(), label = "saveProgress")
    Column {
        ScanovaTopBar(
            title = title,
            onBack = if (saving) null else onBack,
            actions = {
                history()
                if (onDone != null) {
                    PrimaryButton(
                        text = stringResource(
                            when {
                                saving -> R.string.feature_scan_editor_saving
                                cropping -> R.string.feature_scan_editor_crop_apply
                                else -> R.string.feature_scan_editor_done
                            },
                        ),
                        onClick = onDone,
                        loading = saving,
                        enabled = enabled,
                        icon = Icons.Rounded.Check,
                        modifier = Modifier.padding(end = Spacing.sm),
                    )
                }
            },
        )
        AnimatedVisibility(visible = saving, enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit())) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** [bar]: the tools' own place in the panel beside the page; null when they are the bar under everything. */
@Composable
private fun EditorContent(
    state: EditorUiState,
    viewModel: EditorViewModel,
    cropRefusal: Int?,
    bar: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val editable = !state.saving
    // A preview that could not be made is mentioned for a moment; save problems stay until the next try.
    LaunchedEffect(state.problem) {
        if (state.problem == EditorProblem.PREVIEW_FAILED) {
            delay(PROBLEM_VISIBLE_MILLIS)
            viewModel.onProblemShown()
        }
    }
    val page: @Composable (Modifier) -> Unit = {
        EditorPager(
            state = state,
            onPageSelected = viewModel::onPageSelected,
            onPreviewNeeded = viewModel::onPreviewNeeded,
            onStroke = viewModel::onStroke,
            onBlackout = viewModel::onBlackout,
            onPlacingMoved = viewModel::onPlacingMoved,
            onPlacingScaled = viewModel::onPlacingScaled,
            modifier = it,
        )
    }
    val strip: @Composable () -> Unit = {
        PageThumbStrip(
            pages = state.pages.map { StripPage(it.id, it.thumbnail, it.id in state.rendering) },
            selectedIndex = state.selectedIndex,
            enabled = editable,
            onSelect = viewModel::onPageSelected,
            onMove = viewModel::onMovePage,
            modifier = Modifier.padding(vertical = Spacing.xs),
        )
    }
    // While something is being placed, its bar stands in for the strip and the tools: first this, then the rest.
    val placing = state.placing
    val tools: @Composable () -> Unit = {
        if (placing != null) {
            PlacingBar(
                placing = placing,
                onColor = viewModel::onPlacingColor,
                onChange = if (placing.content is PlacedContent.Signed) viewModel::onSignaturePadOpened else viewModel::onWrite,
                onCancel = viewModel::onPlacingCancelled,
                onPlace = viewModel::onPlace,
            )
        } else {
            EditorPanels(state = state, viewModel = viewModel)
        }
    }
    val showStrip = placing == null && state.pages.size > 1
    if (bar != null) {
        PageBesideTools(page = page, modifier = modifier, tabs = bar.takeIf { placing == null }, strip = strip.takeIf { showStrip }) {
            ProblemBanner(problem = state.problem)
            CropRefusal(cropRefusal)
            tools()
        }
    } else {
        Column(modifier = modifier) {
            ProblemBanner(problem = state.problem)
            CropRefusal(cropRefusal)
            page(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
            )
            // An open panel takes the place of the other pages, so the page itself stays large.
            if (showStrip && state.panel == null) strip()
            tools()
        }
    }
}

/** The tools used all the time, for the selected page; the rest is under "More". */
@Composable
private fun EditorBar(state: EditorUiState, viewModel: EditorViewModel, onCropRefused: (reason: Int) -> Unit) {
    val selected = state.selected ?: return
    val number = state.selectedIndex + 1
    val enabled = !state.saving
    // The curl model is looking at this page: crop and flatten wait for its answer.
    val flattening = selected.id in state.flatteningPageIds
    EditingBar(
        enabled = enabled,
        more = buildList {
            if (selected.canFlatten && PageFlattener.canRun) {
                add(
                    MoreAction(
                        label = stringResource(R.string.feature_scan_flatten_description, number),
                        icon = Icons.Rounded.Straighten,
                        checked = selected.edit.flatten?.isValid == true,
                        // Something is blacked out: another shape would move the page below it.
                        enabled = !flattening && !selected.outlineLocked,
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
                    // A document keeps at least one page.
                    onDelete = { viewModel.onDeleteRequested(selected.id) }.takeIf { state.pages.size > 1 },
                ),
            )
        },
    ) {
        ToolButton(
            icon = Icons.Rounded.PhotoFilter,
            label = stringResource(R.string.feature_scan_look_filters),
            description = stringResource(R.string.feature_scan_look_filters),
            enabled = enabled,
            open = state.panel == EditorPanel.LOOK,
            onClick = { viewModel.onPanelToggled(EditorPanel.LOOK) },
        )
        ToolButton(
            icon = Icons.Rounded.Crop,
            label = stringResource(R.string.feature_scan_tool_crop),
            description = stringResource(R.string.feature_scan_review_adjust, number),
            enabled = enabled && !flattening,
            onClick = {
                when {
                    !selected.source.hasOriginal -> onCropRefused(R.string.feature_scan_editor_no_original)
                    selected.outlineLocked -> onCropRefused(R.string.feature_scan_editor_blackout_locks)
                    else -> viewModel.onCropStart()
                }
            },
        )
        ToolButton(
            icon = Icons.AutoMirrored.Rounded.RotateRight,
            label = stringResource(R.string.feature_scan_tool_turn),
            description = stringResource(R.string.feature_scan_rotate_right_description, number),
            enabled = enabled,
            onClick = { viewModel.onRotate(1) },
        )
        ToolButton(
            icon = Icons.Rounded.Draw,
            label = stringResource(R.string.feature_scan_tab_markup),
            description = stringResource(R.string.feature_scan_tab_markup),
            enabled = enabled,
            open = state.panel == EditorPanel.MARKUP,
            onClick = { viewModel.onPanelToggled(EditorPanel.MARKUP) },
        )
    }
}

/** The panel that is open, for the selected page. */
@Composable
private fun EditorPanels(state: EditorUiState, viewModel: EditorViewModel) {
    val selected = state.selected ?: return
    val editable = !state.saving
    AnimatedContent(
        targetState = state.panel,
        transitionSpec = { fadeIn(Motion.enter()) togetherWith fadeOut(Motion.exit()) },
        label = "editorPanel",
    ) { panel ->
        when (panel) {
            null -> Spacer(Modifier.fillMaxWidth())
            EditorPanel.LOOK -> LookPanel(
                look = selected.edit.look,
                thumbnails = state.live.thumbnails.takeIf { state.live.layers?.pageId == selected.id }.orEmpty(),
                mode = state.lookMode,
                enabled = editable,
                cleanupAvailable = state.cleanupAvailable,
                onModeChange = viewModel::onLookModeChange,
                onFilterSelected = viewModel::onFilterSelected,
                onLookChange = viewModel::onLookChange,
                onLookChangeFinished = viewModel::onLookChangeFinished,
            )
            EditorPanel.MARKUP -> MarkupTools(
                tool = state.markupTool,
                colorIndex = state.markupColor,
                widthIndex = state.markupWidth,
                canClear = selected.edit.markup.isNotEmpty(),
                enabled = editable,
                onTool = viewModel::onMarkupToolSelected,
                onColor = viewModel::onMarkupColorSelected,
                onWidth = viewModel::onMarkupWidthSelected,
                onSign = viewModel::onSign,
                onWrite = viewModel::onWrite,
                onClear = viewModel::onClearMarkup,
            )
        }
    }
}

@Composable
private fun CropRefusal(reason: Int?) {
    if (reason != null) {
        MessageBanner(
            text = stringResource(reason),
            tone = BannerTone.Info,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )
    }
}

@Composable
private fun ProblemBanner(problem: EditorProblem?) {
    AnimatedVisibility(
        visible = problem != null,
        enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
        exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
    ) {
        MessageBanner(
            text = stringResource(
                when (problem) {
                    EditorProblem.RENDER_FAILED -> R.string.feature_scan_editor_render_failed
                    EditorProblem.PREVIEW_FAILED -> R.string.feature_scan_editor_preview_failed
                    EditorProblem.LOAD_FAILED -> R.string.feature_scan_editor_load_failed
                    EditorProblem.FLATTEN_FAILED -> R.string.feature_scan_flatten_failed
                    EditorProblem.CLEANUP_FAILED -> R.string.feature_scan_cleanup_failed
                    else -> R.string.feature_scan_editor_save_failed
                },
            ),
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        )
    }
}

/**
 * The page's original, upright, with its crop outline to drag. [buttons]: shown
 * in the panel beside it; null when they are the bar under everything.
 */
@Composable
private fun CropContent(
    state: EditorUiState,
    viewModel: EditorViewModel,
    buttons: (@Composable (Modifier) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val crop = state.crop ?: return
    val canvas: @Composable (Modifier) -> Unit = {
        CropCanvas(
            photo = crop.image,
            outline = crop.outline,
            enabled = !crop.detecting,
            onCornerMoved = viewModel::onCropCornerMoved,
            onCornerNudged = viewModel::onCropCornerNudged,
            modifier = it,
        )
    }
    if (buttons != null) {
        PageBesideTools(page = canvas, modifier = modifier) {
            CropNotes(nothingFound = crop.nothingFound)
            buttons(Modifier.padding(Spacing.lg))
        }
    } else {
        Column(modifier = modifier) {
            CropNotes(nothingFound = crop.nothingFound)
            canvas(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CropNotes(nothingFound: Boolean) {
    Column {
        Text(
            text = stringResource(R.string.feature_scan_crop_instruction),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm),
        )
        AnimatedVisibility(
            visible = nothingFound,
            enter = fadeIn(Motion.enter()) + expandVertically(Motion.enter()),
            exit = fadeOut(Motion.exit()) + shrinkVertically(Motion.exit()),
        ) {
            MessageBanner(
                text = stringResource(R.string.feature_scan_crop_nothing_detected),
                tone = BannerTone.Info,
                modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
            )
        }
    }
}

@Composable
private fun CropButtons(detecting: Boolean, onAutoDetect: () -> Unit, onWholePage: () -> Unit, modifier: Modifier = Modifier) {
    ButtonRow(modifier) {
        SecondaryButton(
            text = stringResource(R.string.feature_scan_crop_auto_detect),
            onClick = onAutoDetect,
            enabled = !detecting,
            icon = Icons.Rounded.AutoFixHigh,
        )
        SecondaryButton(
            text = stringResource(R.string.feature_scan_crop_whole_photo),
            onClick = onWholePage,
            enabled = !detecting,
            icon = Icons.Rounded.Fullscreen,
        )
    }
}

private const val PROBLEM_VISIBLE_MILLIS = 4_000L
