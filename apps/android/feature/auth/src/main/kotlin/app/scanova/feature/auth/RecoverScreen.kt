package app.scanova.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.theme.Spacing

/**
 * "Forgot your password?": a recovery code and a new password. Signs in, shows the next
 * code, and closes once that is saved.
 */
@Composable
fun RecoverRoute(
    email: String,
    onBack: () -> Unit,
    onRecovered: () -> Unit,
    viewModel: RecoverViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(email) { viewModel.onStart(email) }
    val nextCode = state.nextCode
    if (nextCode != null) {
        SaveCodeScreen(code = nextCode, onSaved = onRecovered)
    } else {
        RecoverScreen(state = state, viewModel = viewModel, onBack = onBack)
    }
}

@Composable
private fun RecoverScreen(state: RecoverUiState, viewModel: RecoverViewModel, onBack: () -> Unit) {
    val focus = LocalFocusManager.current
    val submit = {
        focus.clearFocus()
        viewModel.onRecover()
    }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_recover_title), onBack = onBack) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            Text(
                text = stringResource(R.string.feature_auth_recover_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ServerLine(authority = state.serverLabel)

            ScanovaTextField(
                value = state.email,
                onValueChange = viewModel::onEmailChange,
                label = stringResource(R.string.feature_auth_email_label),
                enabled = !state.isRecovering,
                errorText = if (state.emailInvalid) stringResource(R.string.feature_auth_signup_email_invalid) else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.None,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            ScanovaTextField(
                value = state.code,
                onValueChange = viewModel::onCodeChange,
                label = stringResource(R.string.feature_auth_code_label),
                enabled = !state.isRecovering,
                supportingText = stringResource(R.string.feature_auth_recover_code_hint),
                errorText = if (state.codeIncomplete) stringResource(R.string.feature_auth_recover_code_incomplete) else null,
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Next,
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.Characters,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            PasswordField(
                value = state.newPassword,
                onValueChange = viewModel::onPasswordChange,
                label = stringResource(R.string.feature_auth_new_password_label),
                enabled = !state.isRecovering,
                supportingText = stringResource(R.string.feature_auth_new_password_hint),
                errorText = if (state.passwordTooShort) stringResource(R.string.feature_auth_new_password_too_short) else null,
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )

            val problem = when {
                state.refused -> stringResource(R.string.feature_auth_recover_refused)
                state.unsupported -> stringResource(R.string.feature_auth_recover_unsupported)
                else -> state.error?.authMessage(state.isDefaultServer)
            }
            problem?.let { MessageBanner(text = it) }

            PrimaryButton(
                text = stringResource(R.string.feature_auth_recover_submit),
                onClick = submit,
                loading = state.isRecovering,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.feature_auth_recover_no_code),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )
        }
    }
}
