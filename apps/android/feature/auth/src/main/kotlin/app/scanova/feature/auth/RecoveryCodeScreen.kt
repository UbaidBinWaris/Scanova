package app.scanova.feature.auth

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.scanova.core.designsystem.component.BannerTone
import app.scanova.core.designsystem.component.MessageBanner
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.message
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Makes a recovery code for the signed-in account, or replaces the one there is. */
@Composable
fun RecoveryCodeRoute(onDone: () -> Unit, viewModel: RecoveryCodeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val code = state.code
    if (code != null) {
        SaveCodeScreen(code = code, onSaved = onDone)
    } else {
        CreateCodeScreen(state = state, viewModel = viewModel, onBack = onDone)
    }
}

@Composable
private fun CreateCodeScreen(state: RecoveryCodeUiState, viewModel: RecoveryCodeViewModel, onBack: () -> Unit) {
    val focus = LocalFocusManager.current
    val submit = {
        focus.clearFocus()
        viewModel.onCreate()
    }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_code_label), onBack = onBack) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            Text(
                text = stringResource(R.string.feature_auth_code_create_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.createdAt?.let { at ->
                val date = remember(at) {
                    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(at.atZone(ZoneId.systemDefault()))
                }
                MessageBanner(text = stringResource(R.string.feature_auth_code_replaces, date), tone = BannerTone.Info)
            }
            PasswordField(
                value = state.password,
                onValueChange = viewModel::onPasswordChange,
                label = stringResource(R.string.feature_auth_code_password_label),
                enabled = !state.isCreating,
                errorText = when {
                    state.passwordMissing -> stringResource(R.string.feature_auth_password_required)
                    state.passwordWrong -> stringResource(R.string.feature_auth_code_password_wrong)
                    else -> null
                },
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            state.error?.let { MessageBanner(text = it.message()) }
            PrimaryButton(
                text = stringResource(
                    if (state.createdAt == null) R.string.feature_auth_code_create else R.string.feature_auth_code_create_new,
                ),
                onClick = submit,
                loading = state.isCreating,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
