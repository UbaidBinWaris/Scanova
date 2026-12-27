package app.scanova.feature.documents.sharing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ReadableWidth
import app.scanova.feature.documents.navigation.SharedDocumentDestination
import app.scanova.feature.documents.viewer.HideSystemBars
import app.scanova.feature.documents.viewer.PagePager
import app.scanova.feature.documents.viewer.ThumbnailStrip
import app.scanova.feature.documents.viewer.ViewerContent

/** Reading a document in a shared folder. It can be read and copied, not changed: it may be someone else's. */
@Composable
internal fun SharedDocumentRoute(
    destination: SharedDocumentDestination,
    onBack: () -> Unit,
    onOpenOwnDocument: (documentId: String) -> Unit,
    viewModel: SharedDocumentViewModel = hiltViewModel<SharedDocumentViewModel, SharedDocumentViewModel.Factory> {
        it.create(destination)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.closed) { if (state.closed) onBack() }
    val snackbar = remember { SnackbarHostState() }
    FolderMessages(state.message, snackbar, onOpenOwnDocument, viewModel::onMessageShown)

    val pages = state.content as? ViewerContent.Pages
    val pagerState = rememberPagerState { pages?.aspectRatios?.size ?: 0 }
    var pageOnlyWanted by rememberSaveable { mutableStateOf(false) }
    val pageOnly = pageOnlyWanted && pages != null
    BackHandler(enabled = pageOnly) { pageOnlyWanted = false }
    if (pageOnly) HideSystemBars()

    Scaffold(
        topBar = { if (!pageOnly) ScanovaTopBar(title = destination.title, onBack = onBack) },
        bottomBar = {
            // The own document is in the own library already.
            if (!pageOnly && state.document?.isYours == false) {
                SaveCopyBar(isSaving = state.isSavingCopy, onSave = viewModel::onSaveCopy)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when (val content = state.content) {
                    ViewerContent.Loading -> LoadingState(message = stringResource(R.string.feature_documents_viewer_loading))
                    is ViewerContent.Failed -> if (state.isGone) {
                        ErrorState(message = stringResource(R.string.feature_documents_shared_document_gone))
                    } else {
                        ErrorState(message = content.error.message(), onRetry = viewModel::onRetry)
                    }
                    ViewerContent.PreviewUnsupported -> Unsupported()
                    is ViewerContent.Pages -> PagePager(
                        pages = content,
                        pagerState = pagerState,
                        loadPage = viewModel::page,
                        loadPageDetail = viewModel::pageDetail,
                        find = null,
                        pageOnly = pageOnly,
                        onTogglePageOnly = { pageOnlyWanted = !pageOnlyWanted },
                    )
                }
            }
            if (pages != null && pages.aspectRatios.size > 1 && !pageOnly) {
                ThumbnailStrip(pages = pages, pagerState = pagerState, loadPage = viewModel::page)
            }
        }
    }
}

@Composable
private fun Unsupported() {
    Box(modifier = Modifier.fillMaxSize().padding(Spacing.xl), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.feature_documents_shared_preview_unsupported),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = ReadableWidth),
        )
    }
}

@Composable
private fun SaveCopyBar(isSaving: Boolean, onSave: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Box(modifier = Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = Alignment.Center) {
            PrimaryButton(
                text = stringResource(R.string.feature_documents_save_copy),
                onClick = onSave,
                loading = isSaving,
                icon = Icons.Rounded.Download,
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            )
        }
    }
}
