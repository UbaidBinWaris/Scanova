package app.scanova.feature.tools.code

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.scanova.core.codes.CodeKind
import app.scanova.core.codes.CodeScanner
import app.scanova.core.codes.ScannedCode
import app.scanova.core.codes.WifiSecurity
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaCard
import app.scanova.core.designsystem.component.ScanovaTopBar
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R
import app.scanova.feature.tools.common.ShareIntents
import app.scanova.feature.tools.common.copyToClipboard
import kotlinx.coroutines.launch

/**
 * Reads a QR code or barcode with the camera and offers what can be done with
 * it. Nothing in a code happens by itself: a link shows the site it leads to
 * and opens only when the user says so. Codes are not kept.
 */
@Composable
internal fun CodeReaderRoute(onBack: () -> Unit) {
    // Not saved with the screen: a code can hold a password.
    var code by remember { mutableStateOf<ScannedCode?>(null) }
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    BackHandler(enabled = code != null) { code = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ScanovaTopBar(
                title = stringResource(R.string.feature_tools_read_code),
                onBack = { if (code != null) code = null else onBack() },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val found = code
        if (found == null) {
            CodeScanner(
                kind = CodeKind.ANY,
                instruction = stringResource(R.string.feature_tools_code_instruction),
                permissionReason = stringResource(R.string.feature_tools_code_permission),
                previewDescription = stringResource(R.string.feature_tools_code_preview),
                onCode = {
                    if (code == null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        code = it
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(Spacing.lg),
            )
        } else {
            CodeResult(
                code = found,
                snackbarHostState = snackbarHostState,
                onScanAnother = { code = null },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
        }
    }
}

@Composable
private fun CodeResult(
    code: ScannedCode,
    snackbarHostState: SnackbarHostState,
    onScanAnother: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val noApp = stringResource(R.string.feature_tools_code_no_app)
    val copied = stringResource(R.string.feature_tools_code_copied)
    val copyFailed = stringResource(R.string.feature_tools_code_copy_failed)
    val copyLabel = stringResource(R.string.feature_tools_read_code)
    val chooserTitle = stringResource(R.string.feature_tools_share_chooser_title)
    val open: (Intent) -> Unit = { intent ->
        if (!context.open(intent)) scope.launch { snackbarHostState.showSnackbar(noApp) }
    }
    val copy: (String) -> Unit = { text ->
        val done = copyToClipboard(context, copyLabel, text)
        // Android 13 and later confirm a copy themselves.
        if (!done || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            scope.launch { snackbarHostState.showSnackbar(if (done) copied else copyFailed) }
        }
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            ScanovaCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
                ) {
                    Icon(codeIcon(code), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(codeTitle(code), style = MaterialTheme.typography.titleMedium)
                }
                SelectionContainer(Modifier.padding(top = Spacing.md)) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        codeLines(code).forEachIndexed { index, line ->
                            Text(
                                text = line,
                                style = if (index == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                                color = if (index == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            CodeActions.main(code)?.let { action ->
                PrimaryButton(
                    text = stringResource(action.label),
                    onClick = { open(action.intent) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                val password = (code as? ScannedCode.Wifi)?.password.orEmpty()
                SecondaryButton(
                    text = stringResource(
                        if (password.isEmpty()) R.string.feature_tools_code_copy else R.string.feature_tools_code_copy_password,
                    ),
                    onClick = { copy(password.ifEmpty { code.raw }) },
                    icon = Icons.Rounded.ContentCopy,
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    text = stringResource(R.string.feature_tools_code_share),
                    onClick = { open(ShareIntents.forText(code.raw, copyLabel, chooserTitle)) },
                    icon = Icons.Rounded.Share,
                    modifier = Modifier.weight(1f),
                )
            }
            QuietButton(
                text = stringResource(R.string.feature_tools_code_another),
                onClick = onScanAnother,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun codeIcon(code: ScannedCode): ImageVector = when (code) {
    is ScannedCode.Link -> Icons.Rounded.Language
    is ScannedCode.Wifi -> Icons.Rounded.Wifi
    is ScannedCode.Contact -> Icons.Rounded.Person
    is ScannedCode.Phone -> Icons.Rounded.Call
    is ScannedCode.Email -> Icons.Rounded.Mail
    is ScannedCode.Product -> Icons.Rounded.Sell
    is ScannedCode.Text -> Icons.AutoMirrored.Rounded.Notes
}

@Composable
private fun codeTitle(code: ScannedCode): String = stringResource(
    when (code) {
        is ScannedCode.Link -> R.string.feature_tools_code_type_link
        is ScannedCode.Wifi -> R.string.feature_tools_code_type_wifi
        is ScannedCode.Contact -> R.string.feature_tools_code_type_contact
        is ScannedCode.Phone -> R.string.feature_tools_code_type_phone
        is ScannedCode.Email -> R.string.feature_tools_code_type_email
        is ScannedCode.Product -> R.string.feature_tools_code_type_product
        is ScannedCode.Text -> R.string.feature_tools_code_type_text
    },
)

/** What the code says, the most important line first. */
@Composable
private fun codeLines(code: ScannedCode): List<String> = when (code) {
    is ScannedCode.Link -> listOf(code.host, code.url)
    is ScannedCode.Wifi -> listOf(
        code.network,
        when {
            code.security == WifiSecurity.OPEN || code.password.isEmpty() -> stringResource(R.string.feature_tools_code_wifi_open)
            else -> stringResource(R.string.feature_tools_code_wifi_password, code.password)
        },
    )
    is ScannedCode.Contact -> listOf(code.name, code.organization) + code.phones + code.emails
    is ScannedCode.Phone -> listOf(code.number)
    is ScannedCode.Email -> listOf(code.address, code.subject, code.body)
    is ScannedCode.Product, is ScannedCode.Text -> listOf(code.raw)
}.filter { it.isNotBlank() }.ifEmpty { listOf(code.raw) }

private fun Context.open(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    ScanovaLog.warn("CodeReader", "open_denied", e)
    false
}

private val ContentMaxWidth = 480.dp
