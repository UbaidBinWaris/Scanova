package app.scanova.feature.tools.duplicates

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.model.Document
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.BottomActions
import app.scanova.feature.tools.common.DocumentThumbnail
import app.scanova.feature.tools.common.ThumbnailHeight
import app.scanova.feature.tools.common.ThumbnailWidth
import app.scanova.feature.tools.common.WorkingPanel
import app.scanova.feature.tools.common.documentDetails

@Composable
internal fun DuplicatesRoute(
    onClose: () -> Unit,
    onOpenDocument: (documentId: String) -> Unit,
    viewModel: DuplicatesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val messageText = when (val message = state.message) {
        is DuplicatesMessage.Moved -> pluralStringResource(R.plurals.feature_tools_duplicates_moved, message.ids.size, message.ids.size)
        is DuplicatesMessage.Failed -> message.error.message()
        null -> null
    }
    val undo = stringResource(R.string.feature_tools_undo)
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val moved = (message as? DuplicatesMessage.Moved)?.ids
        val result = snackbarHostState.showSnackbar(
            message = messageText.orEmpty(),
            actionLabel = undo.takeIf { moved != null },
            duration = SnackbarDuration.Long,
        )
        viewModel.onMessageShown(message)
        if (moved != null && result == SnackbarResult.ActionPerformed) viewModel.onUndo(moved)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_tools_duplicates), onBack = onClose) },
        bottomBar = {
            if (state.groups.isNotEmpty()) {
                BottomActions {
                    val count = state.ticked.size
                    PrimaryButton(
                        text = if (count == 0) {
                            stringResource(R.string.feature_tools_duplicates_move_none)
                        } else {
                            pluralStringResource(R.plurals.feature_tools_duplicates_move, count, count)
                        },
                        onClick = viewModel::onMoveToTrash,
                        enabled = count > 0,
                        loading = state.moving,
                        icon = Icons.Rounded.Delete,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val fill = Modifier.fillMaxSize().padding(padding)
        val comparing = state.comparing
        val error = state.error
        when {
            comparing != null -> WorkingPanel(
                title = stringResource(R.string.feature_tools_duplicates_comparing),
                detail = stringResource(R.string.feature_tools_duplicates_progress, comparing.done, comparing.total).takeIf { comparing.total > 0 },
                progress = comparing,
                onCancel = onClose,
                modifier = fill,
            )
            error != null -> ErrorState(message = error.message(), onRetry = viewModel::onCompare, modifier = fill)
            state.groups.isEmpty() -> EmptyState(
                icon = Icons.Rounded.CheckCircle,
                title = stringResource(R.string.feature_tools_duplicates_none_title),
                body = stringResource(R.string.feature_tools_duplicates_none_body),
                actionLabel = stringResource(R.string.feature_tools_action_done),
                onAction = onClose,
                modifier = fill,
            )
            else -> Groups(state, viewModel.covers::cover, viewModel::onToggle, onOpenDocument, fill)
        }
    }
}

@Composable
private fun Groups(
    state: DuplicatesUiState,
    loadCover: suspend (String) -> Bitmap?,
    onToggle: (Document) -> Unit,
    onOpen: (documentId: String) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val width = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()
        item(key = "intro") {
            Column(modifier = width, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    text = pluralStringResource(R.plurals.feature_tools_duplicates_found, state.groups.size, state.groups.size),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.feature_tools_duplicates_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(state.groups, key = { it.documents.first().id }) { group ->
            GroupCard(group, state.ticked, loadCover, onToggle, onOpen, width.animateItem())
        }
    }
}

@Composable
private fun GroupCard(
    group: DuplicateGroup,
    ticked: Set<String>,
    loadCover: suspend (String) -> Bitmap?,
    onToggle: (Document) -> Unit,
    onOpen: (documentId: String) -> Unit,
    modifier: Modifier,
) {
    ScanovaCard(modifier = modifier, contentPadding = PaddingValues(vertical = Spacing.xs)) {
        Text(
            text = stringResource(
                when (group.by) {
                    SameBy.PAGES -> R.string.feature_tools_duplicates_by_pages
                    SameBy.TEXT -> R.string.feature_tools_duplicates_by_text
                    SameBy.PICTURE -> R.string.feature_tools_duplicates_by_picture
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md),
        )
        group.documents.forEach { document ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            DocumentRow(document, document.id in ticked, loadCover, onToggle = { onToggle(document) }, onOpen = { onOpen(document.id) })
        }
        if (group.documents.all { it.id in ticked }) {
            MessageBanner(text = stringResource(R.string.feature_tools_duplicates_all_ticked), modifier = Modifier.padding(Spacing.md))
        }
    }
}

@Composable
private fun DocumentRow(document: Document, ticked: Boolean, loadCover: suspend (String) -> Bitmap?, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = Spacing.xs)) {
        Row(
            modifier = Modifier
                .weight(1f)
                .toggleable(value = ticked, role = Role.Checkbox, onValueChange = { onToggle() })
                .padding(start = Spacing.lg, top = Spacing.md, bottom = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            // The whole row is the switch.
            Checkbox(checked = ticked, onCheckedChange = null)
            DocumentThumbnail(document.id, loadCover, Modifier.size(width = ThumbnailWidth, height = ThumbnailHeight))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = documentDetails(document),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (document.folder.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.feature_tools_duplicates_folder, document.folder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IconButton(onClick = onOpen) {
            Icon(
                imageVector = Icons.Rounded.Visibility,
                contentDescription = stringResource(R.string.feature_tools_duplicates_open, document.title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
