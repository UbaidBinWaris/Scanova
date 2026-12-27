package app.scanova.feature.settings.archive

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.export.ArchiveExporter
import app.scanova.core.data.export.ArchiveSummary
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.KeepScreenOn
import app.scanova.core.designsystem.component.ListRow
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.owner.rememberOwnerRequest
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.ScanovaThemeInfo
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.settings.R
import app.scanova.feature.settings.SettingsGroup

/** How many documents the result names; the archive has a file with all of them. */
private const val PROBLEMS_SHOWN = 5

/** "Your data": everything as one ZIP file. For everyone, with or without an account. */
@Composable
internal fun SaveEverythingGroup(viewModel: SaveEverythingViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ArchiveExporter.MIME_TYPE),
        viewModel::onTargetChosen,
    )
    val choosePlace = { withPrivate: Boolean ->
        viewModel.onContentsChosen(withPrivate)
        try {
            launcher.launch(viewModel.suggestedFileName())
        } catch (_: ActivityNotFoundException) {
            viewModel.onNoPicker()
        }
    }
    val askOwner = rememberOwnerRequest(stringResource(R.string.feature_settings_save_all_private_prompt))
    var askingAboutPrivate by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.feature_settings_section_data)) {
        ListRow(
            title = stringResource(R.string.feature_settings_save_all),
            supporting = stringResource(
                if (state.isEmpty) R.string.feature_settings_save_all_empty else R.string.feature_settings_save_all_body,
            ),
            leadingIcon = Icons.Rounded.FolderZip,
            enabled = state.hasDocuments || state.privateCount > 0,
            onClick = { if (state.privateCount > 0) askingAboutPrivate = true else choosePlace(false) },
        )
    }
    if (askingAboutPrivate) {
        PrivateDialog(
            count = state.privateCount,
            // With nothing but private documents there would be nothing left to save.
            onLeaveOut = { choosePlace(false) }.takeIf { state.hasDocuments },
            onInclude = { if (viewModel.privateIsOpen) choosePlace(true) else askOwner { choosePlace(true) } },
            onDismiss = { askingAboutPrivate = false },
        )
    }
    when (val progress = state.progress) {
        SaveProgress.Idle -> Unit
        is SaveProgress.Saving -> SavingDialog(progress, onStop = viewModel::onStop)
        is SaveProgress.Finished -> FinishedDialog(progress.summary, onClose = viewModel::onResultSeen)
        is SaveProgress.Failed -> FailedDialog(onClose = viewModel::onResultSeen)
    }
}

/** Whether the private documents go into the archive, where everyone who has the file can open them. */
@Composable
private fun PrivateDialog(count: Int, onLeaveOut: (() -> Unit)?, onInclude: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(pluralStringResource(R.plurals.feature_settings_save_all_private_title, count, count)) },
        text = { Text(stringResource(R.string.feature_settings_save_all_private_body)) },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_settings_save_all_private_include),
                onClick = {
                    onDismiss()
                    onInclude()
                },
            )
        },
        dismissButton = {
            if (onLeaveOut == null) {
                QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
            } else {
                QuietButton(
                    text = stringResource(R.string.feature_settings_save_all_private_leave_out),
                    onClick = {
                        onDismiss()
                        onLeaveOut()
                    },
                )
            }
        },
    )
}

/** Stays until the archive is finished or stopped: leaving the screen would end the work. */
@Composable
private fun SavingDialog(progress: SaveProgress.Saving, onStop: () -> Unit) {
    KeepScreenOn()
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.feature_settings_save_all_working)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.feature_settings_save_all_progress, progress.done, progress.total),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(stringResource(R.string.feature_settings_save_all_stay))
            }
        },
        confirmButton = { QuietButton(text = stringResource(R.string.feature_settings_save_all_stop), onClick = onStop) },
    )
}

@Composable
private fun FinishedDialog(summary: ArchiveSummary, onClose: () -> Unit) {
    val complete = summary.problems.isEmpty()
    AlertDialog(
        onDismissRequest = onClose,
        icon = {
            Icon(
                imageVector = if (complete) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (complete) Accent.EMERALD.content(ScanovaThemeInfo.isDark) else MaterialTheme.colorScheme.error,
            )
        },
        title = {
            Text(
                stringResource(
                    if (complete) R.string.feature_settings_save_all_done else R.string.feature_settings_save_all_incomplete,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(pluralStringResource(R.plurals.feature_settings_save_all_saved, summary.saved, summary.saved))
                if (!complete) Problems(summary.problems)
                Text(stringResource(R.string.feature_settings_save_all_unprotected))
            }
        },
        confirmButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_close), onClick = onClose)
        },
    )
}

@Composable
private fun Problems(titles: List<String>) {
    Text(
        text = pluralStringResource(R.plurals.feature_settings_save_all_missing, titles.size, titles.size),
        color = MaterialTheme.colorScheme.onSurface,
    )
    Column {
        titles.take(PROBLEMS_SHOWN).forEach { Text(text = "• $it", color = MaterialTheme.colorScheme.onSurface) }
        val more = titles.size - PROBLEMS_SHOWN
        if (more > 0) Text(pluralStringResource(R.plurals.feature_settings_save_all_more, more, more))
    }
    Text(stringResource(R.string.feature_settings_save_all_missing_hint))
}

@Composable
private fun FailedDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        icon = {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        },
        title = { Text(stringResource(R.string.feature_settings_save_all_failed)) },
        text = { Text(stringResource(R.string.feature_settings_save_all_failed_body)) },
        confirmButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_close), onClick = onClose)
        },
    )
}
