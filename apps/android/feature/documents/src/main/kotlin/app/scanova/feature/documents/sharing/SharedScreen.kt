package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.sharing.Invitation
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingState
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.IconTile
import app.scanova.core.designsystem.component.ListRow
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SectionHeader
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ItemSpacing
import app.scanova.feature.documents.common.ListSkeleton
import app.scanova.feature.documents.common.TypingDialog
import kotlinx.coroutines.launch
import app.scanova.core.designsystem.R as DesignR

/** "Shared": the folders someone has together with other people, and the links they have sent. */
@Composable
internal fun SharedRoute(
    onBack: () -> Unit,
    onOpenFolder: (SharedFolder) -> Unit,
    onInvitation: (Invitation) -> Unit,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    viewModel: SharedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose {}
    }
    var naming by rememberSaveable { mutableStateOf(false) }
    var pasting by rememberSaveable { mutableStateOf(false) }
    var ending by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.created) {
        val created = state.created ?: return@LaunchedEffect
        naming = false
        viewModel.onCreatedOpened()
        onOpenFolder(created)
    }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.feature_documents_link_copied)
    val messageText = when (val message = state.message) {
        null -> null
        SharedMessage.LinkEnded -> stringResource(R.string.feature_documents_link_ended)
        is SharedMessage.Failed -> message.error.message()
    }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(messageText.orEmpty())
        viewModel.onMessageShown(message)
    }

    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_documents_shared), onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val inside = Modifier.padding(padding)
        when (state.access) {
            null -> Unit
            SharingState.UNSUPPORTED -> SharingUnsupported(inside)
            SharingState.SIGNED_OUT -> AccountNeeded(onSignIn, onCreateAccount, inside)
            SharingState.READY -> when (val content = state.content) {
                Loaded.Loading -> ListSkeleton(rows = SKELETON_ROWS, modifier = inside.padding(SharingPadding))
                is Loaded.Failed -> ErrorState(message = content.error.message(), onRetry = viewModel::onRetry, modifier = inside)
                is Loaded.Ready -> RefreshableContent(state.isRefreshing, viewModel::onRefresh, inside) {
                    LazyColumn(
                        contentPadding = SharingPadding,
                        verticalArrangement = Arrangement.spacedBy(ItemSpacing),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        folders(
                            folders = content.value.folders,
                            onOpen = onOpenFolder,
                            onCreate = { naming = true },
                            onJoin = { pasting = true },
                        )
                        links(
                            links = content.value.links,
                            enabled = !state.isWorking,
                            onCopied = { scope.launch { snackbar.showSnackbar(copied) } },
                            onEnd = { ending = it.id },
                        )
                    }
                }
            }
        }
    }

    if (naming) {
        SharedFolderNameDialog(
            current = null,
            isWorking = state.isWorking,
            error = state.createError,
            onSave = viewModel::onCreateFolder,
            onDismiss = {
                naming = false
                viewModel.onCreateDismissed()
            },
        )
    }
    if (pasting) {
        PasteInvitationDialog(
            onInvitation = {
                pasting = false
                onInvitation(it)
            },
            onDismiss = { pasting = false },
        )
    }
    ending?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.feature_documents_link_end_title),
            body = stringResource(R.string.feature_documents_link_end_body),
            confirmLabel = stringResource(R.string.feature_documents_link_end),
            onConfirm = {
                ending = null
                viewModel.onEndLink(id)
            },
            onDismiss = { ending = null },
        )
    }
}

private fun LazyListScope.folders(
    folders: List<SharedFolder>,
    onOpen: (SharedFolder) -> Unit,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
) {
    item(key = "folders") { SectionHeader(stringResource(R.string.feature_documents_shared_folders)) }
    if (folders.isEmpty()) {
        item(key = "no-folders") {
            ScanovaCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    IconTile(icon = Icons.Rounded.Group)
                    Text(
                        text = stringResource(R.string.feature_documents_shared_folders_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.feature_documents_shared_folders_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    items(folders, key = { "folder-${it.id}" }) { folder ->
        ScanovaCard(modifier = Modifier.fillMaxWidth(), onClick = { onOpen(folder) }, contentPadding = NoPadding) {
            ListRow(
                title = folder.name,
                titleMaxLines = 2,
                supporting = folderDetails(folder),
                leadingIcon = Icons.Rounded.Group,
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
    }
    item(key = "folder-actions") {
        Column(
            modifier = Modifier.padding(top = Spacing.xs, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            PrimaryButton(
                text = stringResource(R.string.feature_documents_shared_folder_new),
                onClick = onCreate,
                icon = Icons.Rounded.Add,
                modifier = Modifier.fillMaxWidth(),
            )
            QuietButton(
                text = stringResource(R.string.feature_documents_join_open),
                onClick = onJoin,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun LazyListScope.links(links: List<ShareLink>, enabled: Boolean, onCopied: () -> Unit, onEnd: (ShareLink) -> Unit) {
    item(key = "links") {
        SectionHeader(stringResource(R.string.feature_documents_links))
        Text(
            text = stringResource(if (links.isEmpty()) R.string.feature_documents_links_empty else R.string.feature_documents_links_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.xs),
        )
    }
    items(links, key = { "link-${it.id}" }) { link ->
        ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = NoPadding) {
            LinkItem(link = link, enabled = enabled, onCopied = onCopied, onEnd = { onEnd(link) })
        }
    }
}

/** For an invitation that did not open by itself: its address, or the whole message it came in. */
@Composable
private fun PasteInvitationDialog(onInvitation: (Invitation) -> Unit, onDismiss: () -> Unit) {
    // Not kept when the app is put away: it holds the secret that lets someone in.
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val open = {
        val invitation = Invitation.parse(text)
        if (invitation == null) invalid = true else onInvitation(invitation)
    }
    TypingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feature_documents_join_paste_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ScanovaTextField(
                    value = text,
                    onValueChange = {
                        text = it.take(MAX_PASTED_LENGTH)
                        invalid = false
                    },
                    label = stringResource(R.string.feature_documents_join_paste_label),
                    supportingText = stringResource(R.string.feature_documents_join_paste_hint),
                    errorText = if (invalid) stringResource(R.string.feature_documents_join_paste_invalid) else null,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { open() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_join_paste_next),
                onClick = { open() },
                enabled = text.isNotBlank(),
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

private val NoPadding = PaddingValues(0.dp)
private const val SKELETON_ROWS = 4
private const val MAX_PASTED_LENGTH = 4_000
