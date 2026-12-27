package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.DocumentListItem
import app.scanova.feature.documents.common.ItemSelection
import app.scanova.feature.documents.common.ItemSpacing
import app.scanova.feature.documents.common.ListSkeleton
import app.scanova.feature.documents.common.NoResults
import app.scanova.feature.documents.common.SearchPill
import app.scanova.feature.documents.navigation.AddDocumentsDestination

/** Which of the own documents go in a shared folder. */
@Composable
internal fun AddDocumentsRoute(
    destination: AddDocumentsDestination,
    onDone: () -> Unit,
    viewModel: AddDocumentsViewModel = hiltViewModel<AddDocumentsViewModel, AddDocumentsViewModel.Factory> {
        it.create(destination.folderId)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.added) { if (state.added) onDone() }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_documents_shared_add), onBack = onDone) },
        bottomBar = { if (state.content is Loaded.Ready) AddBar(state, onAdd = viewModel::onAdd) },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize()) {
                when (val content = state.content) {
                    Loaded.Loading -> ListSkeleton(rows = SKELETON_ROWS, modifier = Modifier.padding(SharingPadding))
                    is Loaded.Failed -> ErrorState(message = content.error.message(), onRetry = viewModel::onRetry)
                    is Loaded.Ready -> Choices(state, content.value, destination.folderName, viewModel)
                }
            }
        }
    }
}

@Composable
private fun Choices(state: AddDocumentsUiState, addable: Addable, folderName: String, viewModel: AddDocumentsViewModel) {
    val keyboard = LocalSoftwareKeyboardController.current
    val searching = state.query.isNotBlank()
    if (addable.documents.isEmpty() && addable.waiting == 0 && !searching) {
        Notice(
            icon = Icons.Rounded.Description,
            title = stringResource(R.string.feature_documents_shared_add_empty_title),
            body = stringResource(R.string.feature_documents_shared_add_empty_body),
        )
        return
    }
    SearchPill(
        query = state.query,
        onQueryChange = viewModel::onQueryChange,
        onSearch = { keyboard?.hide() },
        modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    )
    if (addable.documents.isEmpty() && addable.waiting == 0) {
        NoResults(onClearSearch = { viewModel.onQueryChange("") })
        return
    }
    LazyColumn(
        contentPadding = SharingPadding,
        verticalArrangement = Arrangement.spacedBy(ItemSpacing),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "hint") {
            Hint(stringResource(R.string.feature_documents_shared_add_hint, folderName))
        }
        items(addable.documents, key = { it.id }) { document ->
            DocumentListItem(
                document = document,
                signedIn = true,
                loadCover = viewModel::cover,
                onClick = { if (!state.isWorking) viewModel.onToggle(document.id) },
                selection = if (document.id in state.chosen) ItemSelection.SELECTED else ItemSelection.UNSELECTED,
            )
        }
        if (addable.waiting > 0) {
            item(key = "waiting") {
                Hint(pluralStringResource(R.plurals.feature_documents_shared_add_waiting, addable.waiting, addable.waiting))
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(Spacing.xs),
    )
}

@Composable
private fun AddBar(state: AddDocumentsUiState, onAdd: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                state.error?.let { MessageBanner(text = it.message()) }
                val count = state.chosen.size
                PrimaryButton(
                    text = if (count == 0) {
                        stringResource(R.string.feature_documents_shared_add)
                    } else {
                        pluralStringResource(R.plurals.feature_documents_shared_add_count, count, count)
                    },
                    onClick = onAdd,
                    enabled = count > 0,
                    loading = state.isWorking,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private const val SKELETON_ROWS = 6
