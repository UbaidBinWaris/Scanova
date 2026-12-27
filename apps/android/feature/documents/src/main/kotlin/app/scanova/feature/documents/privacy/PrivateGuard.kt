package app.scanova.feature.documents.privacy

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.EmptyState
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.owner.rememberOwnerRequest
import app.scanova.feature.documents.R

/**
 * Shows [content], which is about the documents [documentIds], unless one of them is private and
 * the private folder is locked: then it asks for the phone's owner first. The folder locks by
 * itself, so this can also come up over a document that was open; it is where it was afterwards.
 *
 * @param inDialog [content] is a dialog, see [app.scanova.core.designsystem.owner.DocumentGuard].
 */
@Composable
fun PrivateGuard(documentIds: List<String>, inDialog: Boolean, onLeave: () -> Unit, content: @Composable () -> Unit) {
    PrivateGuard(documentIds, inDialog, onLeave, hiltViewModel(), content)
}

@Composable
private fun PrivateGuard(
    documentIds: List<String>,
    inDialog: Boolean,
    onLeave: () -> Unit,
    viewModel: PrivateGuardViewModel,
    content: @Composable () -> Unit,
) {
    // Not tied to the screen being visible: when the app comes back, the first thing drawn has to be right.
    val isPrivate by viewModel.isPrivate.collectAsState()
    val isOpen by viewModel.isOpen.collectAsState()
    val kept = rememberSaveableStateHolder()
    val known = isPrivate
    when {
        known == null -> Unit
        isOpen || documentIds.none(known) -> kept.SaveableStateProvider(CONTENT) { content() }
        inDialog -> LockedDialog(onOwnerConfirmed = viewModel::onOwnerConfirmed, onLeave = onLeave)
        else -> LockedScreen(onOwnerConfirmed = viewModel::onOwnerConfirmed, onLeave = onLeave)
    }
}

/** Asks for the owner by itself, once; the button is there for another attempt. */
@Composable
private fun LockedScreen(onOwnerConfirmed: () -> Unit, onLeave: () -> Unit) {
    val askOwner = rememberOwnerRequest(stringResource(R.string.feature_documents_private_unlock_prompt))
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked) {
            // Android only asks for a fingerprint in an app that is on screen.
            lifecycle.withResumed {
                asked = true
                askOwner(onOwnerConfirmed)
            }
        }
    }
    Scaffold(topBar = { ScanovaTopBar(title = "", onBack = onLeave) }) { padding ->
        PrivateLocked(onUnlock = { askOwner(onOwnerConfirmed) }, modifier = Modifier.padding(padding))
    }
}

@Composable
private fun LockedDialog(onOwnerConfirmed: () -> Unit, onLeave: () -> Unit) {
    val askOwner = rememberOwnerRequest(stringResource(R.string.feature_documents_private_unlock_prompt))
    AlertDialog(
        onDismissRequest = onLeave,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.feature_documents_private_locked_title)) },
        text = { Text(stringResource(R.string.feature_documents_private_locked_body)) },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_private_unlock),
                onClick = { askOwner(onOwnerConfirmed) },
            )
        },
        dismissButton = { QuietButton(text = stringResource(DesignR.string.core_designsystem_action_close), onClick = onLeave) },
    )
}

/** What there is to see of the private folder while it is locked. */
@Composable
internal fun PrivateLocked(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        EmptyState(
            icon = Icons.Rounded.Lock,
            title = stringResource(R.string.feature_documents_private_locked_title),
            body = stringResource(R.string.feature_documents_private_locked_body),
            actionLabel = stringResource(R.string.feature_documents_private_unlock),
            onAction = onUnlock,
        )
    }
}

/** What moving documents into the private folder means, before it is done: some of it cannot be taken back. */
@Composable
internal fun MoveToPrivateDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(pluralStringResource(R.plurals.feature_documents_private_move_title, count, count)) },
        text = {
            Text(
                text = pluralStringResource(R.plurals.feature_documents_private_move_body, count),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { QuietButton(text = stringResource(R.string.feature_documents_private_move), onClick = onConfirm) },
        dismissButton = { QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss) },
    )
}

private const val CONTENT = "content"
