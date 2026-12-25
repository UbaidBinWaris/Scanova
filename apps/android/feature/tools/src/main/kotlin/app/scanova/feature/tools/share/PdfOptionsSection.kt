package app.scanova.feature.tools.share

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.scanova.core.data.export.PdfOptions
import app.scanova.core.designsystem.component.PasswordField
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.theme.Motion
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R

/**
 * What the shared PDF gets: selectable text, page numbers, a password, a
 * watermark. Folded by default, with the chosen ones named on the closed card.
 * [canChangePages] is false when a document's pages cannot be drawn on this
 * phone; only the PDF as it is can then be shared.
 */
@Composable
internal fun PdfOptionsSection(
    options: PdfOptions,
    canChangePages: Boolean,
    enabled: Boolean,
    onOptions: (PdfOptions) -> Unit,
    modifier: Modifier = Modifier,
    /** The user came for the password: opens unfolded, with the cursor in it. */
    startWithPassword: Boolean = false,
) {
    var open by rememberSaveable { mutableStateOf(startWithPassword) }
    val passwordFocus = remember { FocusRequester() }
    var focusPassword by rememberSaveable { mutableStateOf(startWithPassword && canChangePages) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.quick(), label = "pdfOptionsArrow")
    val openState = stringResource(if (open) R.string.feature_tools_pdf_options_open else R.string.feature_tools_pdf_options_closed)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { open = !open }
                    .semantics { stateDescription = openState }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(stringResource(R.string.feature_tools_pdf_options), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (canChangePages) chosen(options) else stringResource(R.string.feature_tools_format_needs_android_11),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(turn),
                )
            }
            AnimatedVisibility(visible = open) {
                Column(Modifier.padding(bottom = Spacing.lg)) {
                    val usable = enabled && canChangePages
                    OptionSwitch(
                        title = stringResource(R.string.feature_tools_pdf_selectable_text),
                        body = stringResource(R.string.feature_tools_pdf_selectable_text_body),
                        checked = options.selectableText,
                        enabled = usable,
                        onChecked = { onOptions(options.copy(selectableText = it)) },
                    )
                    OptionSwitch(
                        title = stringResource(R.string.feature_tools_pdf_page_numbers),
                        body = stringResource(R.string.feature_tools_pdf_page_numbers_body),
                        checked = options.pageNumbers,
                        enabled = usable,
                        onChecked = { onOptions(options.copy(pageNumbers = it)) },
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = Spacing.lg).padding(top = Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        ScanovaTextField(
                            value = options.watermark,
                            onValueChange = { onOptions(options.copy(watermark = it.take(PdfOptions.MAX_WATERMARK_LENGTH))) },
                            label = stringResource(R.string.feature_tools_pdf_watermark),
                            supportingText = stringResource(R.string.feature_tools_pdf_watermark_body),
                            enabled = usable,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PasswordField(
                            value = options.password,
                            onValueChange = { onOptions(options.copy(password = it.take(PdfOptions.MAX_PASSWORD_LENGTH))) },
                            label = stringResource(R.string.feature_tools_pdf_password),
                            supportingText = stringResource(R.string.feature_tools_pdf_password_body),
                            enabled = usable,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(passwordFocus),
                        )
                        LaunchedEffect(Unit) {
                            if (focusPassword) {
                                focusPassword = false
                                passwordFocus.requestFocus()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Selectable text, password": what the closed card says is on. */
@Composable
private fun chosen(options: PdfOptions): String = listOfNotNull(
    stringResource(R.string.feature_tools_pdf_selectable_text).takeIf { options.selectableText },
    stringResource(R.string.feature_tools_pdf_page_numbers).takeIf { options.pageNumbers },
    stringResource(R.string.feature_tools_pdf_chosen_watermark).takeIf { options.watermark.isNotBlank() },
    stringResource(R.string.feature_tools_pdf_chosen_password).takeIf { options.password.isNotEmpty() },
).joinToString(" · ").ifEmpty { stringResource(R.string.feature_tools_pdf_options_none) }

@Composable
private fun OptionSwitch(title: String, body: String, checked: Boolean, enabled: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
