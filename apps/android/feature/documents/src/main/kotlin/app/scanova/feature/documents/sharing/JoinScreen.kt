package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.sharing.InvitationPreview
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.message
import app.scanova.feature.documents.R
import app.scanova.feature.documents.navigation.JoinDestination

/** An invitation to a shared folder: what it is for, and joining it. */
@Composable
internal fun JoinRoute(
    destination: JoinDestination,
    onBack: () -> Unit,
    onJoined: (SharedFolder) -> Unit,
    onShowFolders: () -> Unit,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    viewModel: JoinViewModel = hiltViewModel<JoinViewModel, JoinViewModel.Factory> { it.create(destination) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.joined) {
        val folder = state.joined ?: return@LaunchedEffect
        viewModel.onJoinedOpened()
        onJoined(folder)
    }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_documents_join_title), onBack = onBack) },
    ) { padding ->
        val inside = Modifier.padding(padding)
        when (val step = state.step) {
            JoinStep.Loading -> LoadingState(modifier = inside, message = stringResource(R.string.feature_documents_join_loading))
            JoinStep.Unsupported -> SharingUnsupported(inside)
            JoinStep.SignedOut -> AccountNeeded(
                onSignIn = onSignIn,
                onCreateAccount = onCreateAccount,
                title = stringResource(R.string.feature_documents_join_signed_out_title),
                body = stringResource(R.string.feature_documents_join_signed_out_body),
                modifier = inside,
            )
            JoinStep.Incomplete -> Useless(
                title = stringResource(R.string.feature_documents_join_incomplete_title),
                body = stringResource(R.string.feature_documents_join_incomplete_body),
                onShowFolders = onShowFolders,
                modifier = inside,
            )
            JoinStep.Dead -> Useless(
                title = stringResource(R.string.feature_documents_join_dead_title),
                body = stringResource(R.string.feature_documents_join_dead_body),
                onShowFolders = onShowFolders,
                modifier = inside,
            )
            is JoinStep.Failed -> ErrorState(message = step.error.message(), onRetry = viewModel::onRetry, modifier = inside)
            is JoinStep.Invited -> Invited(step.preview, state, viewModel::onJoin, onBack, inside)
        }
    }
}

@Composable
private fun Invited(preview: InvitationPreview, state: JoinUiState, onJoin: () -> Unit, onLater: () -> Unit, modifier: Modifier) {
    val facts = if (preview.alreadyIn) {
        stringResource(R.string.feature_documents_join_already)
    } else {
        stringResource(R.string.feature_documents_join_visible) + " " +
            stringResource(R.string.feature_documents_join_until, endDate(preview.expiresAt))
    }
    Notice(
        icon = Icons.Rounded.Group,
        title = preview.folderName,
        body = ownAccess(preview.access, preview.ownerName) + "\n\n" + facts,
        modifier = modifier,
    ) {
        state.joinError?.let { MessageBanner(text = it.message()) }
        PrimaryButton(
            text = stringResource(
                if (preview.alreadyIn) R.string.feature_documents_join_open_folder else R.string.feature_documents_join_action,
            ),
            onClick = onJoin,
            loading = state.isJoining,
            modifier = Modifier.fillMaxWidth(),
        )
        QuietButton(
            text = stringResource(R.string.feature_documents_join_later),
            onClick = onLater,
            enabled = !state.isJoining,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Useless(title: String, body: String, onShowFolders: () -> Unit, modifier: Modifier) {
    Notice(icon = Icons.Rounded.LinkOff, title = title, body = body, modifier = modifier) {
        SecondaryButton(
            text = stringResource(R.string.feature_documents_join_show_folders),
            onClick = onShowFolders,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
