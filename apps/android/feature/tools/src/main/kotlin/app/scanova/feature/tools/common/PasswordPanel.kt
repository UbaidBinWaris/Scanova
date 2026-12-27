package app.scanova.feature.tools.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import app.scanova.core.designsystem.component.IconTile
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R

/**
 * Asks for the password of a locked PDF. What is typed is used once, to open
 * the file, and kept nowhere.
 *
 * @param attempt how often a wrong password was given; the field is emptied after each.
 * @param cancelLabel what not giving one means here ("Skip this file", "Choose another PDF").
 */
@Composable
internal fun PasswordPanel(
    fileName: String?,
    attempt: Int,
    onUnlock: (String) -> Unit,
    cancelLabel: String,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var password by remember(attempt) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val unlock = { if (password.isNotEmpty()) onUnlock(password) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(icon = Icons.Rounded.Lock)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(
                text = stringResource(R.string.feature_tools_locked_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = if (fileName != null) {
                    stringResource(R.string.feature_tools_locked_body_named, fileName)
                } else {
                    stringResource(R.string.feature_tools_locked_body)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = ReadableWidth),
            )
        }
        PasswordField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.feature_tools_locked_password),
            errorText = stringResource(R.string.feature_tools_locked_wrong).takeIf { attempt > 0 && password.isEmpty() },
            imeAction = ImeAction.Go,
            keyboardActions = KeyboardActions(onGo = { unlock() }),
            modifier = Modifier
                .widthIn(max = ReadableWidth)
                .fillMaxWidth()
                .focusRequester(focus),
        )
        PrimaryButton(
            text = stringResource(R.string.feature_tools_locked_unlock),
            onClick = unlock,
            enabled = password.isNotEmpty(),
            modifier = Modifier
                .widthIn(max = ReadableWidth)
                .fillMaxWidth(),
        )
        QuietButton(text = cancelLabel, onClick = onCancel)
    }
}
