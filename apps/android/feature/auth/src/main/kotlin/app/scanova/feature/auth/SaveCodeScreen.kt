package app.scanova.feature.auth

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import app.scanova.core.common.util.copyToClipboard
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.Spacing
import kotlinx.coroutines.launch

/**
 * A new recovery code, shown this one time. Leaving is a choice: Back asks first,
 * because the server cannot show the code again.
 */
@Composable
internal fun SaveCodeScreen(code: String, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var askBeforeLeaving by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.feature_auth_code_label)
    val copied = stringResource(R.string.feature_auth_code_copied)
    val copyFailed = stringResource(R.string.feature_auth_code_copy_failed)

    BackHandler { askBeforeLeaving = true }
    Scaffold(
        topBar = { ScanovaTopBar(title = stringResource(R.string.feature_auth_code_save_title)) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        FormBody(modifier = Modifier.padding(padding)) {
            Text(
                text = stringResource(R.string.feature_auth_code_save_intro),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ScanovaCard(modifier = Modifier.fillMaxWidth(), containerColor = raisedCardColor()) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CodeGroups(code)
                    SecondaryButton(
                        text = stringResource(R.string.feature_auth_code_copy),
                        icon = Icons.Rounded.ContentCopy,
                        onClick = {
                            val done = copyToClipboard(context, label, code)
                            // Android 13 and later confirm a copy themselves.
                            if (!done || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                scope.launch { snackbar.showSnackbar(if (done) copied else copyFailed) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            BenefitRow(
                icon = Icons.Rounded.Replay,
                title = stringResource(R.string.feature_auth_code_once_title),
                body = stringResource(R.string.feature_auth_code_once_body),
                accent = Accent.TEAL,
            )
            BenefitRow(
                icon = Icons.Rounded.Key,
                title = stringResource(R.string.feature_auth_code_secret_title),
                body = stringResource(R.string.feature_auth_code_secret_body),
                accent = Accent.AMBER,
            )
            PrimaryButton(
                text = stringResource(R.string.feature_auth_code_saved),
                onClick = onSaved,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (askBeforeLeaving) {
        AlertDialog(
            onDismissRequest = { askBeforeLeaving = false },
            title = { Text(stringResource(R.string.feature_auth_code_leave_title)) },
            text = { Text(stringResource(R.string.feature_auth_code_leave_body)) },
            confirmButton = {
                QuietButton(text = stringResource(R.string.feature_auth_code_leave_confirm), onClick = onSaved)
            },
            dismissButton = {
                QuietButton(
                    text = stringResource(R.string.feature_auth_code_leave_stay),
                    onClick = { askBeforeLeaving = false },
                )
            },
        )
    }
}

/** The code in groups of four that wrap as a whole, read out letter by letter. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodeGroups(code: String) {
    val groups = remember(code) { RecoveryCodes.groups(code) }
    val spoken = remember(groups) { groups.joinToString(", ") { it.toList().joinToString(" ") } }
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        groups.forEach { group ->
            Text(
                text = group,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            )
        }
    }
}
