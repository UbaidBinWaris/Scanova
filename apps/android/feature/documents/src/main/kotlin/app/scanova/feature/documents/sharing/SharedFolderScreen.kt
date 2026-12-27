package app.scanova.feature.documents.sharing

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.FolderContents
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.FolderMember
import app.scanova.core.data.sharing.FolderPeople
import app.scanova.core.data.sharing.OpenInvitation
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.designsystem.component.ErrorState
import app.scanova.core.designsystem.component.IconTile
import app.scanova.core.designsystem.component.ListRow
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.SectionHeader
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ItemSpacing
import app.scanova.feature.documents.common.ListSkeleton
import app.scanova.feature.documents.common.hairline
import app.scanova.feature.documents.navigation.SharedFolderDestination
import kotlinx.coroutines.launch

/** One shared folder: its documents, the people in it, and what this person may do here. */
@Composable
internal fun SharedFolderRoute(
    destination: SharedFolderDestination,
    onBack: () -> Unit,
    onOpenDocument: (FolderDocument) -> Unit,
    onOpenOwnDocument: (documentId: String) -> Unit,
    onAddDocuments: () -> Unit,
    viewModel: SharedFolderViewModel = hiltViewModel<SharedFolderViewModel, SharedFolderViewModel.Factory> {
        it.create(destination.folderId)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.closed) { if (state.closed) onBack() }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.feature_documents_link_copied)
    FolderMessages(state.message, snackbar, onOpenOwnDocument, viewModel::onMessageShown)

    val contents = state.content.valueOrNull
    Scaffold(
        topBar = {
            ScanovaTopBar(
                title = contents?.folder?.name ?: destination.name,
                onBack = onBack,
                actions = { if (contents != null) FolderMenu(contents.folder.access, viewModel::onShowDialog) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val inside = Modifier.padding(padding)
        when (val content = state.content) {
            Loaded.Loading -> ListSkeleton(rows = SKELETON_ROWS, modifier = inside.padding(SharingPadding))
            is Loaded.Failed -> if (state.isGone) {
                Notice(
                    icon = Icons.Rounded.Group,
                    title = stringResource(R.string.feature_documents_shared_folder_gone_title),
                    body = stringResource(R.string.feature_documents_shared_folder_gone_body),
                    modifier = inside,
                ) {
                    SecondaryButton(
                        text = stringResource(R.string.feature_documents_join_show_folders),
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                ErrorState(message = content.error.message(), onRetry = viewModel::onRetry, modifier = inside)
            }
            is Loaded.Ready -> RefreshableContent(state.isRefreshing, viewModel::onRefresh, inside) {
                LazyColumn(
                    contentPadding = SharingPadding,
                    verticalArrangement = Arrangement.spacedBy(ItemSpacing),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "header") {
                        FolderHeader(
                            folder = content.value.folder,
                            isEmpty = content.value.documents.isEmpty(),
                            onAddDocuments = onAddDocuments,
                            onInvite = { viewModel.onShowDialog(SharedFolderDialog.Invite) },
                        )
                    }
                    documents(
                        contents = content.value,
                        copying = state.copying,
                        enabled = !state.isWorking,
                        viewModel = viewModel,
                        onOpen = onOpenDocument,
                        onAddDocuments = onAddDocuments,
                    )
                    people(
                        folder = content.value.folder,
                        people = content.value.people,
                        enabled = !state.isWorking,
                        onRemove = { viewModel.onShowDialog(SharedFolderDialog.RemoveMember(it)) },
                        onWithdraw = viewModel::onWithdraw,
                    )
                }
                if (state.isWorking && state.copying == null) {
                    LinearProgressIndicator(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                    )
                }
            }
        }
    }

    if (contents != null) {
        SharedFolderDialogs(
            state = state,
            folder = contents.folder,
            viewModel = viewModel,
            onCopied = { scope.launch { snackbar.showSnackbar(copied) } },
        )
    }
}

/** Says what happened, once. A copy that was saved can be opened from there. */
@Composable
internal fun FolderMessages(
    message: FolderMessage?,
    snackbar: SnackbarHostState,
    onOpenOwnDocument: (documentId: String) -> Unit,
    onShown: (FolderMessage) -> Unit,
) {
    val text = when (message) {
        null -> null
        is FolderMessage.Failed -> message.error.message()
        is FolderMessage.CopySaved -> stringResource(R.string.feature_documents_save_copy_done)
        FolderMessage.TakenOut -> stringResource(R.string.feature_documents_shared_taken_out)
        is FolderMessage.MemberRemoved -> stringResource(R.string.feature_documents_people_removed, message.name)
        FolderMessage.InvitationWithdrawn -> stringResource(R.string.feature_documents_invite_withdrawn)
    }
    val open = stringResource(R.string.feature_documents_save_copy_open)
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val saved = (message as? FolderMessage.CopySaved)?.documentId
        val result = snackbar.showSnackbar(
            message = text.orEmpty(),
            actionLabel = open.takeIf { saved != null },
            duration = if (saved != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        // Only once it was seen: clearing the message restarts this effect, which takes the snackbar away.
        onShown(message)
        if (saved != null && result == SnackbarResult.ActionPerformed) onOpenOwnDocument(saved)
    }
}

@Composable
private fun FolderMenu(access: FolderAccess, onShow: (SharedFolderDialog) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choose = { dialog: SharedFolderDialog ->
        open = false
        onShow(dialog)
    }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.feature_documents_shared_folder_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (access == FolderAccess.OWNER) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.feature_documents_shared_folder_rename)) },
                    onClick = { choose(SharedFolderDialog.Rename) },
                )
                DropdownMenuItem(
                    text = { DestructiveText(stringResource(R.string.feature_documents_shared_folder_delete)) },
                    onClick = { choose(SharedFolderDialog.End) },
                )
            } else {
                DropdownMenuItem(
                    text = { DestructiveText(stringResource(R.string.feature_documents_shared_folder_leave)) },
                    onClick = { choose(SharedFolderDialog.End) },
                )
            }
        }
    }
}

@Composable
private fun DestructiveText(text: String) = Text(text, color = MaterialTheme.colorScheme.error)

/** Whose folder it is, and the two things that make it grow. An empty one has its own, bigger call to add. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderHeader(folder: SharedFolder, isEmpty: Boolean, onAddDocuments: () -> Unit, onInvite: () -> Unit) {
    Column(modifier = Modifier.padding(bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(
            text = ownAccess(folder.access, folder.ownerName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.xs),
        )
        val canAdd = folder.access.canAdd && !isEmpty
        val isOwner = folder.access == FolderAccess.OWNER
        if (canAdd || isOwner) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                if (canAdd) {
                    PrimaryButton(
                        text = stringResource(R.string.feature_documents_shared_add),
                        onClick = onAddDocuments,
                        icon = Icons.Rounded.Add,
                    )
                }
                if (isOwner) {
                    SecondaryButton(
                        text = stringResource(R.string.feature_documents_invite),
                        onClick = onInvite,
                        icon = Icons.Rounded.PersonAdd,
                    )
                }
            }
        }
    }
}

// ── Documents ───────────────────────────────────────────────────────────

private fun LazyListScope.documents(
    contents: FolderContents,
    copying: String?,
    enabled: Boolean,
    viewModel: SharedFolderViewModel,
    onOpen: (FolderDocument) -> Unit,
    onAddDocuments: () -> Unit,
) {
    val folder = contents.folder
    item(key = "documents") { SectionHeader(stringResource(R.string.feature_documents_shared_folder_documents)) }
    if (contents.documents.isEmpty()) {
        item(key = "no-documents") { NoDocuments(folder.access.canAdd, onAddDocuments, viewModel::onRefresh) }
    }
    items(contents.documents, key = { "document-${it.id}" }) { document ->
        FolderDocumentItem(
            document = document,
            enabled = enabled,
            isCopying = copying == document.id,
            loadCover = viewModel::cover,
            onOpen = { onOpen(document) },
            onSaveCopy = { viewModel.onSaveCopy(document) }.takeIf { !document.isYours },
            onTakeOut = { viewModel.onTakeOut(document) }.takeIf { document.isYours || folder.access == FolderAccess.OWNER },
        )
    }
}

@Composable
private fun NoDocuments(canAdd: Boolean, onAddDocuments: () -> Unit, onLookAgain: () -> Unit) {
    ScanovaCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            IconTile(icon = Icons.Rounded.Description)
            Text(
                text = stringResource(R.string.feature_documents_shared_folder_empty_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    if (canAdd) R.string.feature_documents_shared_folder_empty_add else R.string.feature_documents_shared_folder_empty_look,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canAdd) {
                PrimaryButton(
                    text = stringResource(R.string.feature_documents_shared_add),
                    onClick = onAddDocuments,
                    icon = Icons.Rounded.Add,
                    modifier = Modifier.padding(top = Spacing.sm),
                )
            } else {
                SecondaryButton(
                    text = stringResource(R.string.feature_documents_shared_folder_look_again),
                    onClick = onLookAgain,
                    modifier = Modifier.padding(top = Spacing.sm),
                )
            }
        }
    }
}

@Composable
private fun FolderDocumentItem(
    document: FolderDocument,
    enabled: Boolean,
    isCopying: Boolean,
    loadCover: suspend (FolderDocument) -> Bitmap?,
    onOpen: () -> Unit,
    onSaveCopy: (() -> Unit)?,
    onTakeOut: (() -> Unit)?,
) {
    ScanovaCard(modifier = Modifier.fillMaxWidth(), onClick = onOpen, contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SharedCover(document, loadCover)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = folderDocumentDetails(document),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isCopying) {
                val description = stringResource(R.string.feature_documents_save_copy_working)
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(Spacing.md)
                        .size(Spacing.xl)
                        .semantics { contentDescription = description },
                )
            } else {
                DocumentMenu(document.title, enabled, onSaveCopy, onTakeOut)
            }
        }
    }
}

@Composable
private fun DocumentMenu(title: String, enabled: Boolean, onSaveCopy: (() -> Unit)?, onTakeOut: (() -> Unit)?) {
    if (onSaveCopy == null && onTakeOut == null) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.feature_documents_shared_document_more, title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onSaveCopy != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.feature_documents_save_copy)) },
                    onClick = {
                        open = false
                        onSaveCopy()
                    },
                )
            }
            if (onTakeOut != null) {
                DropdownMenuItem(
                    text = { DestructiveText(stringResource(R.string.feature_documents_shared_take_out)) },
                    onClick = {
                        open = false
                        onTakeOut()
                    },
                )
            }
        }
    }
}

/** The document's first page, or a document symbol. Decorative: its title is next to it. */
@Composable
private fun SharedCover(document: FolderDocument, loadCover: suspend (FolderDocument) -> Bitmap?) {
    val cover by produceState<Bitmap?>(initialValue = null, document.id, document.contentSha256) { value = loadCover(document) }
    Box(
        modifier = Modifier
            .size(width = CoverWidth, height = CoverHeight)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(hairline(), MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = cover
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Spacing.xl),
            )
        }
    }
}

// ── People ──────────────────────────────────────────────────────────────

private fun LazyListScope.people(
    folder: SharedFolder,
    people: FolderPeople,
    enabled: Boolean,
    onRemove: (FolderMember) -> Unit,
    onWithdraw: (OpenInvitation) -> Unit,
) {
    val isOwner = folder.access == FolderAccess.OWNER
    item(key = "people") {
        SectionHeader(stringResource(R.string.feature_documents_people), Modifier.padding(top = Spacing.lg))
        ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
            PersonRow(
                name = people.ownerName,
                isYou = isOwner,
                details = stringResource(R.string.feature_documents_people_owner),
            )
            people.members.forEach { member ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val may = stringResource(accessLabel(member.access))
                PersonRow(
                    name = member.name,
                    isYou = member.isYou,
                    details = listOfNotNull(may, member.email).joinToString("\n"),
                ) {
                    if (isOwner) {
                        val description = stringResource(R.string.feature_documents_people_remove_name, member.name)
                        QuietButton(
                            text = stringResource(R.string.feature_documents_people_remove),
                            onClick = { onRemove(member) },
                            enabled = enabled,
                            destructive = true,
                            modifier = Modifier.semantics { contentDescription = description },
                        )
                    }
                }
            }
            people.invitations.forEach { invitation ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ListRow(
                    title = stringResource(R.string.feature_documents_invite_open),
                    supporting = stringResource(
                        R.string.feature_documents_two_facts,
                        stringResource(accessLabel(invitation.access)),
                        stringResource(R.string.feature_documents_invite_open_until, endDate(invitation.expiresAt)),
                    ),
                    leadingIcon = Icons.Rounded.Mail,
                    leadingTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    trailing = {
                        QuietButton(
                            text = stringResource(R.string.feature_documents_invite_withdraw),
                            onClick = { onWithdraw(invitation) },
                            enabled = enabled,
                            destructive = true,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PersonRow(name: String, isYou: Boolean, details: String, trailing: (@Composable () -> Unit)? = null) {
    ListRow(
        title = if (isYou) stringResource(R.string.feature_documents_people_you, name) else name,
        titleMaxLines = 2,
        supporting = details,
        leadingIcon = Icons.Rounded.Person,
        trailing = trailing,
    )
}

/** What someone else may do in a folder. */
internal fun accessLabel(access: FolderAccess): Int = when (access) {
    FolderAccess.OWNER -> R.string.feature_documents_people_owner
    FolderAccess.CONTRIBUTOR -> R.string.feature_documents_people_can_add
    FolderAccess.VIEWER -> R.string.feature_documents_people_can_look
}

private val CoverWidth = 48.dp
private val CoverHeight = 64.dp
private const val SKELETON_ROWS = 4
