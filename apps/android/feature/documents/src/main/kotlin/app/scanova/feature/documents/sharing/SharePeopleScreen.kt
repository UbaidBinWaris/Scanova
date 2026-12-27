package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.model.Document
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.ListRow
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.SectionHeader
import app.scanova.core.designsystem.component.ToggleRow
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ChoiceChips
import app.scanova.feature.documents.common.InlineError
import app.scanova.feature.documents.navigation.SharePeopleDestination
import kotlinx.coroutines.launch

private enum class ShareWay(val label: Int) {
    LINK(R.string.feature_documents_share_way_link),
    FOLDER(R.string.feature_documents_share_way_folder),
}

/** Shares documents with other people: with anyone through a link, or with members in a shared folder. */
@Composable
internal fun SharePeopleRoute(
    destination: SharePeopleDestination,
    onBack: () -> Unit,
    onShared: (SharedFolder) -> Unit,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    viewModel: SharePeopleViewModel = hiltViewModel<SharePeopleViewModel, SharePeopleViewModel.Factory> {
        it.create(destination.documentIds)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.sharedIn) { state.sharedIn?.let(onShared) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.feature_documents_link_copied)
    val onCopied: () -> Unit = { scope.launch { snackbar.showSnackbar(copied) } }

    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_documents_share_people), onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val inside = Modifier.padding(padding)
        when (state.access) {
            null -> Unit
            SharingState.UNSUPPORTED -> SharingUnsupported(inside)
            SharingState.SIGNED_OUT -> AccountNeeded(onSignIn, onCreateAccount, inside)
            SharingState.READY -> when (val readiness = state.readiness) {
                null -> LoadingState(modifier = inside)
                ShareReadiness.Gone -> Notice(
                    icon = Icons.Rounded.Description,
                    title = stringResource(R.string.feature_documents_share_people),
                    body = stringResource(R.string.feature_documents_share_gone),
                    modifier = inside,
                )
                is ShareReadiness.Waiting -> WaitingForBackup(readiness, inside)
                is ShareReadiness.Refused -> BackupRefused(readiness.document, viewModel::onRetryBackup, inside)
                ShareReadiness.Ready -> ShareForm(destination.documentIds.size, state, viewModel, onCopied, inside)
            }
        }
    }

    if (state.isNamingFolder) {
        SharedFolderNameDialog(
            current = null,
            isWorking = state.isWorking,
            error = state.error,
            onSave = viewModel::onCreateFolder,
            onDismiss = viewModel::onNamingDismissed,
        )
    }
}

/** Others see what is on the server, so the backup has to be done first. It goes on by itself. */
@Composable
private fun WaitingForBackup(waiting: ShareReadiness.Waiting, modifier: Modifier) {
    val description = stringResource(R.string.feature_documents_share_waiting_count, waiting.done, waiting.total)
    Notice(
        icon = Icons.Rounded.CloudUpload,
        title = stringResource(R.string.feature_documents_share_waiting_title),
        body = stringResource(R.string.feature_documents_share_waiting_body),
        modifier = modifier,
    ) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = description },
        )
        if (waiting.total > 1) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun BackupRefused(document: Document, onRetry: (documentId: String) -> Unit, modifier: Modifier) {
    val reason = document.syncError?.message().orEmpty()
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        InlineError(
            message = (stringResource(R.string.feature_documents_share_backup_failed, document.title) + " " + reason).trim(),
            onRetry = { onRetry(document.id) },
        )
    }
}

@Composable
private fun ShareForm(
    documentCount: Int,
    state: SharePeopleUiState,
    viewModel: SharePeopleViewModel,
    onCopied: () -> Unit,
    modifier: Modifier,
) {
    var way by rememberSaveable { mutableStateOf(ShareWay.LINK) }
    Box(modifier = modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(SharingPadding),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            WhatIsShared(state.titles)
            val link = state.link
            if (link != null) {
                LinkReady(link, onCopied)
                return@Column
            }
            WayChoice(way, enabled = !state.isWorking) {
                way = it
                viewModel.onErrorSeen()
            }
            // While a name is being typed the message is in that dialog.
            state.error?.takeIf { !state.isNamingFolder }?.let { MessageBanner(text = it.message()) }
            when (way) {
                ShareWay.LINK -> if (documentCount > SharingRepository.MAX_LINK_DOCUMENTS) {
                    MessageBanner(
                        text = stringResource(
                            R.string.feature_documents_share_link_too_many,
                            SharingRepository.MAX_LINK_DOCUMENTS,
                        ),
                        tone = BannerTone.Info,
                    )
                } else {
                    LinkForm(isWorking = state.isWorking, onCreate = viewModel::onCreateLink)
                    if (state.existing.isNotEmpty()) ExistingLinks(state.existing, onCopied)
                }
                ShareWay.FOLDER -> FolderChoice(
                    folders = state.folders,
                    enabled = !state.isWorking,
                    onChoose = viewModel::onAddTo,
                    onCreate = viewModel::onNameFolder,
                    onRetry = viewModel::loadShared,
                )
            }
        }
    }
}

/** The title of the document, or how many there are. */
@Composable
private fun WhatIsShared(titles: List<String>) {
    Text(
        text = titles.singleOrNull()
            ?: pluralStringResource(R.plurals.feature_documents_document_count, titles.size, titles.size),
        style = MaterialTheme.typography.titleMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun WayChoice(way: ShareWay, enabled: Boolean, onChoose: (ShareWay) -> Unit) {
    val description = stringResource(R.string.feature_documents_share_way)
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
    ) {
        ShareWay.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = way == option,
                onClick = { onChoose(option) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index, ShareWay.entries.size),
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Text(stringResource(option.label))
            }
        }
    }
}

@Composable
private fun LinkForm(isWorking: Boolean, onCreate: (days: Int, password: String?) -> Unit) {
    var days by rememberSaveable { mutableIntStateOf(DEFAULT_DAYS) }
    var withPassword by rememberSaveable { mutableStateOf(false) }
    // Not kept when the app is put away: a password belongs in memory only.
    var password by remember { mutableStateOf("") }
    var tooShort by remember { mutableStateOf(false) }
    val create = {
        if (withPassword && password.length < SharingRepository.MIN_LINK_PASSWORD_LENGTH) {
            tooShort = true
        } else {
            onCreate(days, password.takeIf { withPassword })
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Text(
            text = stringResource(R.string.feature_documents_share_link_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChoiceChips(
            title = stringResource(R.string.feature_documents_share_link_days),
            options = LINK_DAYS,
            selected = days,
            label = { pluralStringResource(R.plurals.feature_documents_days, it, it) },
            onChoose = { days = it },
        )
        ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            ToggleRow(
                title = stringResource(R.string.feature_documents_share_link_password),
                supporting = stringResource(R.string.feature_documents_share_link_password_body),
                icon = Icons.Rounded.Lock,
                checked = withPassword,
                onCheckedChange = {
                    withPassword = it
                    tooShort = false
                },
                enabled = !isWorking,
            )
            if (withPassword) {
                val least = SharingRepository.MIN_LINK_PASSWORD_LENGTH
                PasswordField(
                    value = password,
                    onValueChange = {
                        password = it.take(SharingRepository.MAX_LINK_PASSWORD_LENGTH)
                        tooShort = false
                    },
                    label = stringResource(R.string.feature_documents_link_password),
                    errorText = if (tooShort) {
                        pluralStringResource(R.plurals.feature_documents_share_link_password_short, least, least)
                    } else {
                        null
                    },
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.md),
                )
            }
        }
        PrimaryButton(
            text = stringResource(R.string.feature_documents_share_link_create),
            onClick = { create() },
            loading = isWorking,
            icon = Icons.Rounded.Link,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LinkReady(link: ShareLink, onCopied: () -> Unit) {
    SectionHeader(stringResource(R.string.feature_documents_share_link_ready))
    AddressBox(
        address = link.address,
        sendSubject = stringResource(R.string.feature_documents_link_send_subject),
        onCopied = onCopied,
    )
    Text(
        text = stringResource(
            if (link.hasPassword) {
                R.string.feature_documents_share_link_ready_body_password
            } else {
                R.string.feature_documents_share_link_ready_body
            },
            endDate(link.expiresAt),
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Links that show the document already. They are ended under "Shared". */
@Composable
private fun ExistingLinks(links: List<ShareLink>, onCopied: () -> Unit) {
    Column {
        SectionHeader(stringResource(R.string.feature_documents_share_link_existing))
        ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            links.forEachIndexed { index, link ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LinkItem(link = link, enabled = true, onCopied = onCopied, onEnd = null)
            }
        }
    }
}

@Composable
private fun FolderChoice(
    folders: Loaded<List<SharedFolder>>,
    enabled: Boolean,
    onChoose: (SharedFolder) -> Unit,
    onCreate: () -> Unit,
    onRetry: () -> Unit,
) {
    when (folders) {
        Loaded.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is Loaded.Failed -> InlineError(message = folders.error.message(), onRetry = onRetry)
        is Loaded.Ready -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Text(
                text = stringResource(
                    if (folders.value.isEmpty()) {
                        R.string.feature_documents_share_folder_none
                    } else {
                        R.string.feature_documents_share_folder_body
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (folders.value.isEmpty()) {
                PrimaryButton(
                    text = stringResource(R.string.feature_documents_shared_folder_new),
                    onClick = onCreate,
                    enabled = enabled,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                    folders.value.forEachIndexed { index, folder ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ListRow(
                            title = folder.name,
                            titleMaxLines = 2,
                            supporting = folderDetails(folder),
                            leadingIcon = Icons.Rounded.Group,
                            enabled = enabled,
                            onClick = { onChoose(folder) },
                        )
                    }
                }
                SecondaryButton(
                    text = stringResource(R.string.feature_documents_shared_folder_new),
                    onClick = onCreate,
                    enabled = enabled,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** How long a link can work, in days; the website offers the same. */
private val LINK_DAYS = listOf(1, 7, 30, 90)
private const val DEFAULT_DAYS = 7
