package app.scanova.feature.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.data.auth.DeletionProgress
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.KeepScreenOn
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.ToggleRow
import app.scanova.core.designsystem.component.message
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing

/** Deletes the signed-in account for good, and says what became of it. */
@Composable
fun DeleteAccountRoute(onDone: () -> Unit, viewModel: DeleteAccountViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val step = state.step) {
        is DeleteAccountStep.Form -> DeleteForm(state = state, problem = step.problem, viewModel = viewModel, onBack = onDone)
        is DeleteAccountStep.Working -> WorkingScreen(step = step, onStop = viewModel::onStop)
        is DeleteAccountStep.Deleted -> DeletedScreen(documentsKept = step.documentsKept, onDone = onDone)
    }
}

@Composable
private fun DeleteForm(
    state: DeleteAccountUiState,
    problem: DeletionProblem?,
    viewModel: DeleteAccountViewModel,
    onBack: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val passwordFocus = remember { FocusRequester() }
    // The form opens again from the top, and the field that needs another try is further down.
    LaunchedEffect(state.passwordWrong) { if (state.passwordWrong) passwordFocus.requestFocus() }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_delete_title), onBack = onBack) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            // First: after a try that failed the form opens again from the top.
            problem?.let { MessageBanner(text = it.text()) }
            Text(
                text = stringResource(R.string.feature_auth_delete_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BenefitRow(
                icon = Icons.Rounded.CloudOff,
                title = stringResource(R.string.feature_auth_delete_server_title),
                body = stringResource(R.string.feature_auth_delete_server_body),
                accent = Accent.AMBER,
            )
            BenefitRow(
                icon = Icons.Rounded.Devices,
                title = stringResource(R.string.feature_auth_delete_devices_title),
                body = stringResource(R.string.feature_auth_delete_devices_body),
                accent = Accent.SLATE,
            )
            ScanovaCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                ToggleRow(
                    title = stringResource(R.string.feature_auth_delete_keep_title),
                    supporting = stringResource(R.string.feature_auth_delete_keep_body),
                    icon = Icons.Rounded.PhoneAndroid,
                    checked = state.keepDocuments,
                    onCheckedChange = viewModel::onKeepDocumentsChange,
                )
            }
            if (!state.keepDocuments) {
                MessageBanner(text = stringResource(R.string.feature_auth_delete_keep_off), tone = BannerTone.Info)
            }
            PasswordField(
                value = state.password,
                onValueChange = viewModel::onPasswordChange,
                label = stringResource(R.string.feature_auth_code_password_label),
                errorText = when {
                    state.passwordMissing -> stringResource(R.string.feature_auth_password_required)
                    state.passwordWrong -> stringResource(R.string.feature_auth_code_password_wrong)
                    else -> null
                },
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
            )
            UnderstoodRow(
                checked = state.understood,
                missing = state.understoodMissing,
                onCheckedChange = viewModel::onUnderstoodChange,
            )
            PrimaryButton(
                text = stringResource(R.string.feature_auth_delete_submit),
                onClick = {
                    focus.clearFocus()
                    viewModel.onDelete()
                },
                destructive = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The whole row is the checkbox. */
@Composable
private fun UnderstoodRow(checked: Boolean, missing: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val hint = stringResource(R.string.feature_auth_delete_understood_missing)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .semantics { if (missing) error(hint) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = if (missing) {
                CheckboxDefaults.colors(uncheckedColor = MaterialTheme.colorScheme.error)
            } else {
                CheckboxDefaults.colors()
            },
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(text = stringResource(R.string.feature_auth_delete_understood), style = MaterialTheme.typography.bodyMedium)
            if (missing) {
                Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun DeletionProblem.text(): String = when (this) {
    is DeletionProblem.DocumentMissing -> stringResource(R.string.feature_auth_delete_document_missing, title, error.message())
    is DeletionProblem.NotAsked -> stringResource(R.string.feature_auth_delete_not_asked, error.message())
    is DeletionProblem.Refused -> error.message()
    DeletionProblem.NoAnswer -> stringResource(R.string.feature_auth_delete_no_answer)
}

/** Back means "stop" while that is still possible, and nothing afterwards. */
@Composable
private fun WorkingScreen(step: DeleteAccountStep.Working, onStop: () -> Unit) {
    KeepScreenOn()
    BackHandler(onBack = onStop)
    val left = when (val progress = step.progress) {
        is DeletionProgress.Fetching -> progress.left
        is DeletionProgress.Checking -> progress.left
        DeletionProgress.Deleting -> 0
    }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_delete_title)) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            Text(
                text = stringResource(
                    when {
                        step.stopping -> R.string.feature_auth_delete_stopping
                        step.progress is DeletionProgress.Fetching -> R.string.feature_auth_delete_fetching
                        step.progress is DeletionProgress.Checking -> R.string.feature_auth_delete_checking
                        else -> R.string.feature_auth_delete_deleting
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            // Always a line, so that the button below does not move away from a finger.
            Text(
                text = if (left > 0) pluralStringResource(R.plurals.feature_auth_delete_left, left, left) else "",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.feature_auth_delete_stay),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (step.progress != DeletionProgress.Deleting) {
                SecondaryButton(
                    text = stringResource(R.string.feature_auth_delete_stop),
                    onClick = onStop,
                    enabled = step.canStop,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DeletedScreen(documentsKept: Boolean, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_delete_title)) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            Text(
                text = stringResource(R.string.feature_auth_delete_done_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            Text(
                text = stringResource(
                    if (documentsKept) R.string.feature_auth_delete_done_kept else R.string.feature_auth_delete_done_erased,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryButton(
                text = stringResource(R.string.feature_auth_delete_done),
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
