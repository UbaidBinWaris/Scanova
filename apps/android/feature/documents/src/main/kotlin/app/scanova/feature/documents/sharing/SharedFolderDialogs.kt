package app.scanova.feature.documents.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import app.scanova.core.common.result.AppError
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.NewInvitation
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.core.designsystem.R as DesignR

/** Whatever is open on top of a shared folder. */
@Composable
internal fun SharedFolderDialogs(
    state: SharedFolderUiState,
    folder: SharedFolder,
    viewModel: SharedFolderViewModel,
    onCopied: () -> Unit,
) {
    when (val dialog = state.dialog) {
        null -> Unit
        SharedFolderDialog.Rename -> SharedFolderNameDialog(
            current = folder.name,
            isWorking = state.isWorking,
            error = state.dialogError,
            onSave = viewModel::onRename,
            onDismiss = viewModel::onDismissDialog,
        )
        SharedFolderDialog.End -> EndDialog(folder, state, onConfirm = viewModel::onEnd, onDismiss = viewModel::onDismissDialog)
        SharedFolderDialog.Invite -> InviteDialog(
            isWorking = state.isWorking,
            error = state.dialogError,
            onInvite = viewModel::onInvite,
            onDismiss = viewModel::onDismissDialog,
        )
        is SharedFolderDialog.Invited -> InvitedDialog(dialog.invitation, onCopied, onDismiss = viewModel::onDismissDialog)
        is SharedFolderDialog.RemoveMember -> ConfirmDialog(
            title = stringResource(R.string.feature_documents_people_remove_title, dialog.member.name),
            body = stringResource(R.string.feature_documents_people_remove_body),
            confirmLabel = stringResource(R.string.feature_documents_people_remove_confirm),
            onConfirm = { viewModel.onRemoveMember(dialog.member) },
            onDismiss = viewModel::onDismissDialog,
            isWorking = state.isWorking,
            error = state.dialogError,
        )
    }
}

/** Deleting the folder for everyone, or leaving someone else's. */
@Composable
private fun EndDialog(folder: SharedFolder, state: SharedFolderUiState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val isOwner = folder.access == FolderAccess.OWNER
    ConfirmDialog(
        title = stringResource(
            if (isOwner) R.string.feature_documents_shared_folder_delete_title else R.string.feature_documents_shared_folder_leave_title,
            folder.name,
        ),
        body = stringResource(
            if (isOwner) R.string.feature_documents_shared_folder_delete_body else R.string.feature_documents_shared_folder_leave_body,
        ),
        confirmLabel = stringResource(
            if (isOwner) R.string.feature_documents_shared_folder_delete else R.string.feature_documents_shared_folder_leave,
        ),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        isWorking = state.isWorking,
        error = state.dialogError,
    )
}

/** What the invited person may do, then the invitation itself. */
@Composable
private fun InviteDialog(isWorking: Boolean, error: AppError?, onInvite: (FolderAccess) -> Unit, onDismiss: () -> Unit) {
    var access by rememberSaveable { mutableStateOf(FolderAccess.VIEWER) }
    AlertDialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        title = { Text(stringResource(R.string.feature_documents_invite_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (error != null) MessageBanner(text = error.message())
                Text(stringResource(R.string.feature_documents_invite_hint))
                Column(modifier = Modifier.selectableGroup()) {
                    listOf(
                        FolderAccess.VIEWER to R.string.feature_documents_people_can_look_hint,
                        FolderAccess.CONTRIBUTOR to R.string.feature_documents_people_can_add_hint,
                    ).forEach { (option, hint) ->
                        AccessOption(
                            label = stringResource(accessLabel(option)),
                            hint = stringResource(hint),
                            selected = access == option,
                            enabled = !isWorking,
                            onClick = { access = option },
                        )
                    }
                }
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_invite_create),
                onClick = { onInvite(access) },
                enabled = !isWorking,
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss, enabled = !isWorking)
        },
    )
}

@Composable
private fun AccessOption(label: String, hint: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(text = hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The new invitation's address. The server does not keep it, so this is the only time it can be copied. */
@Composable
private fun InvitedDialog(invitation: NewInvitation, onCopied: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        // Only with the button: a tap beside the dialog must not throw the address away.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.feature_documents_invite_ready_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(stringResource(R.string.feature_documents_invite_ready_body, endDate(invitation.expiresAt)))
                AddressBox(
                    address = invitation.address,
                    sendSubject = stringResource(R.string.feature_documents_invite_send_subject),
                    onCopied = onCopied,
                )
                MessageBanner(text = stringResource(R.string.feature_documents_invite_ready_once), tone = BannerTone.Info)
            }
        },
        confirmButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_close), onClick = onDismiss)
        },
    )
}
