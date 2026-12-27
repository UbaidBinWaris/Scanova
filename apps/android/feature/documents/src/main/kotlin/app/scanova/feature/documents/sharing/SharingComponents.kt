package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.scanova.core.common.result.AppError
import app.scanova.core.common.util.copyToClipboard
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.designsystem.component.BadgeTone
import app.scanova.core.designsystem.component.IconTile
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.StatusBadge
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ReadableWidth
import app.scanova.feature.documents.common.TypingDialog
import app.scanova.core.designsystem.R as DesignR

/** A whole screen that says one thing, in the middle, and what to do next. Scrolls when it does not fit. */
@Composable
internal fun Notice(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(Spacing.xl)
                .widthIn(max = ReadableWidth),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconTile(icon = icon, size = NoticeTileSize)
            Spacer(Modifier.height(Spacing.lg))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.xl))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                content = actions,
            )
        }
    }
}

/** Sharing needs an account: the two ways to get one. */
@Composable
internal fun AccountNeeded(
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.feature_documents_sharing_account_title),
    body: String = stringResource(R.string.feature_documents_sharing_account_body),
) {
    Notice(icon = Icons.Rounded.Group, title = title, body = body, modifier = modifier) {
        PrimaryButton(
            text = stringResource(R.string.feature_documents_sharing_create_account),
            onClick = onCreateAccount,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(
            text = stringResource(R.string.feature_documents_sharing_sign_in),
            onClick = onSignIn,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SharingUnsupported(modifier: Modifier = Modifier) {
    Notice(
        icon = Icons.Rounded.Group,
        title = stringResource(R.string.feature_documents_shared),
        body = stringResource(R.string.feature_documents_sharing_unsupported),
        modifier = modifier,
    )
}

/** A list from the server that is fetched again by pulling it down. Keeps to the middle of a wide screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshableContent(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = ContentMaxWidth)
                .fillMaxSize(),
            content = content,
        )
    }
}

/** An address to copy or send on, and the two ways to do it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddressBox(address: String, sendSubject: String, onCopied: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    text = address,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(Spacing.md),
                )
            }
        }
        val copy = rememberCopy(address, onCopied)
        val send = rememberSend(address, sendSubject)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            PrimaryButton(text = stringResource(R.string.feature_documents_link_send), onClick = send, icon = Icons.Rounded.Share)
            SecondaryButton(text = stringResource(R.string.feature_documents_link_copy), onClick = copy, icon = Icons.Rounded.ContentCopy)
        }
    }
}

@Composable
private fun rememberCopy(address: String, onCopied: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val label = stringResource(R.string.feature_documents_shared)
    return { if (copyToClipboard(context, label, address)) onCopied() }
}

@Composable
private fun rememberSend(address: String, subject: String): () -> Unit {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.feature_documents_send_title)
    return { sendAddress(context, address, subject, chooserTitle) }
}

/** A link its owner made: what it shows, until when, whether it was opened; to copy or send again, or to end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LinkItem(
    link: ShareLink,
    enabled: Boolean,
    onCopied: () -> Unit,
    /** Null where a link is only shown. */
    onEnd: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            text = linkTitle(link.documents),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (link.stopped) {
                stringResource(R.string.feature_documents_link_stopped_body)
            } else {
                stringResource(
                    R.string.feature_documents_two_facts,
                    stringResource(R.string.feature_documents_link_until, endDate(link.expiresAt)),
                    if (link.openCount == 0) {
                        stringResource(R.string.feature_documents_link_not_opened)
                    } else {
                        pluralStringResource(R.plurals.feature_documents_link_opened, link.openCount, link.openCount)
                    },
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (link.hasPassword || link.stopped) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), modifier = Modifier.padding(top = Spacing.xs)) {
                if (link.hasPassword) {
                    StatusBadge(stringResource(R.string.feature_documents_link_password), Icons.Rounded.Lock, BadgeTone.Neutral)
                }
                if (link.stopped) {
                    StatusBadge(stringResource(R.string.feature_documents_link_stopped), Icons.Rounded.Block, BadgeTone.Critical)
                }
            }
        }
        val copy = rememberCopy(link.address, onCopied)
        val send = rememberSend(link.address, stringResource(R.string.feature_documents_link_send_subject))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (!link.stopped) {
                QuietButton(text = stringResource(R.string.feature_documents_link_copy), onClick = copy, enabled = enabled)
                QuietButton(text = stringResource(R.string.feature_documents_link_send), onClick = send, enabled = enabled)
            }
            if (onEnd != null) {
                QuietButton(
                    text = stringResource(R.string.feature_documents_link_end),
                    onClick = onEnd,
                    enabled = enabled,
                    destructive = true,
                )
            }
        }
    }
}

/** Asks for the name of a new shared folder, or with [current] a new name for one. */
@Composable
internal fun SharedFolderNameDialog(
    current: String?,
    isWorking: Boolean,
    error: AppError?,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val canSave = !isWorking && name.isNotBlank() && name.trim() != current
    TypingDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = {
            Text(
                stringResource(
                    if (current == null) R.string.feature_documents_shared_folder_new else R.string.feature_documents_shared_folder_rename,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (error != null) MessageBanner(text = error.message())
                ScanovaTextField(
                    value = name,
                    onValueChange = { name = it.take(SharingRepository.MAX_FOLDER_NAME_LENGTH) },
                    label = stringResource(R.string.feature_documents_shared_folder_name),
                    supportingText = if (current == null) stringResource(R.string.feature_documents_shared_folder_new_hint) else null,
                    enabled = !isWorking,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(name) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(
                    if (current == null) {
                        R.string.feature_documents_shared_folder_create
                    } else {
                        R.string.feature_documents_shared_folder_rename_save
                    },
                ),
                onClick = { onSave(name) },
                enabled = canSave,
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss, enabled = !isWorking)
        },
    )
}

/** Asks before something is taken away. */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isWorking: Boolean = false,
    error: AppError? = null,
) {
    AlertDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (error != null) MessageBanner(text = error.message())
                Text(body)
            }
        },
        confirmButton = { QuietButton(text = confirmLabel, onClick = onConfirm, enabled = !isWorking, destructive = true) },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss, enabled = !isWorking)
        },
    )
}

/** Around the lists of the sharing screens. */
internal val SharingPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm, bottom = Spacing.xxl)

private val NoticeTileSize = 64.dp
