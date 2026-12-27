package app.scanova.feature.tools.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.scanova.core.data.forms.FormField
import app.scanova.core.data.forms.FormFieldKind
import app.scanova.core.data.forms.FormOption
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.tools.R

/**
 * Below the form's page: the field being filled in, large enough to type in
 * whatever its size on the paper, with the way to the next one; or, with no
 * field chosen, the ways to finish.
 */
@Composable
internal fun FieldBar(
    form: OpenForm,
    onType: (String) -> Unit,
    onPress: () -> Unit,
    onOption: (Int) -> Unit,
    onStep: (by: Int) -> Unit,
    onCloseField: () -> Unit,
    onSave: (sign: Boolean) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .imePadding(),
    ) {
        Box(modifier = Modifier.navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                val index = form.active
                val field = form.activeField
                if (index == null || field == null) {
                    Finish(changed = form.changed, onStart = { onStep(1) }, onSave = onSave)
                } else {
                    val name = field.label ?: stringResource(R.string.feature_tools_form_field_number, index + 1)
                    val isLast = index == form.fields.lastIndex
                    when {
                        field.takesText -> TextInput(
                            index = index,
                            field = field,
                            name = name,
                            typed = form.typed,
                            isLast = isLast,
                            onType = onType,
                            onOption = onOption,
                            onNext = { if (isLast) onCloseField() else onStep(1) },
                        )
                        field.options.isNotEmpty() -> {
                            FieldName(name)
                            Options(field.options, field.multiSelect, isSelected = { it.selected }, onOption)
                        }
                        field.kind == FormFieldKind.SIGNATURE -> {
                            FieldName(name)
                            Hint(stringResource(R.string.feature_tools_form_signature_hint))
                            SecondaryButton(
                                text = stringResource(R.string.feature_tools_form_save_and_sign),
                                onClick = { onSave(true) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> Tick(field, name, onPress)
                    }
                    Steps(index, form.fields.size, onStep, onCloseField)
                }
            }
        }
    }
}

/** No field is open: what to do next. */
@Composable
private fun Finish(changed: Boolean, onStart: () -> Unit, onSave: (sign: Boolean) -> Unit) {
    if (!changed) {
        Hint(stringResource(R.string.feature_tools_form_hint))
        PrimaryButton(
            text = stringResource(R.string.feature_tools_form_start),
            onClick = onStart,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Hint(stringResource(R.string.feature_tools_form_save_hint))
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SecondaryButton(
            text = stringResource(R.string.feature_tools_form_save_and_sign),
            onClick = { onSave(true) },
            modifier = Modifier.weight(1f),
        )
        PrimaryButton(
            text = stringResource(R.string.feature_tools_form_save),
            onClick = { onSave(false) },
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * A field to type in. The same text field serves every field, so the keyboard
 * stays up on the way through the form.
 */
@Composable
private fun TextInput(
    index: Int,
    field: FormField,
    name: String,
    typed: String,
    isLast: Boolean,
    onType: (String) -> Unit,
    onOption: (Int) -> Unit,
    onNext: () -> Unit,
) {
    // The screen's own copy: what comes back from the PDF would be a moment behind a fast typist.
    var shown by remember { mutableStateOf(index) }
    var input by remember { mutableStateOf(typed.withCursorAtEnd()) }
    if (shown != index) {
        shown = index
        input = typed.withCursorAtEnd()
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(index) { focus.requestFocus() }
    OutlinedTextField(
        value = input,
        onValueChange = { wanted ->
            val text = field.maxLength?.let(wanted.text::take) ?: wanted.text
            val textChanged = text != input.text
            input = if (text == wanted.text) wanted else text.withCursorAtEnd()
            if (textChanged) onType(text)
        },
        label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Only when the limit is near: "3 of 100" helps nobody.
        supportingText = field.maxLength?.takeIf { it - input.text.length <= NEAR_LIMIT }?.let { max ->
            { Text(stringResource(R.string.feature_tools_form_max_length, input.text.length, max)) }
        },
        singleLine = !field.multiLine,
        maxLines = if (field.multiLine) MULTI_LINE_ROWS else 1,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            // In a field with several lines the key makes a new one.
            imeAction = when {
                field.multiLine -> ImeAction.Default
                isLast -> ImeAction.Done
                else -> ImeAction.Next
            },
        ),
        keyboardActions = KeyboardActions(onNext = { onNext() }, onDone = { onNext() }),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus),
    )
    if (field.options.isNotEmpty()) {
        Options(field.options, multiSelect = false, isSelected = { it.label == input.text }) { option ->
            input = field.options[option].label.withCursorAtEnd()
            onOption(option)
        }
    }
}

private fun String.withCursorAtEnd() = TextFieldValue(this, TextRange(length))

/** The choices of a list; long lists scroll. */
@Composable
private fun Options(options: List<FormOption>, multiSelect: Boolean, isSelected: (FormOption) -> Boolean, onOption: (Int) -> Unit) {
    LazyColumn(modifier = Modifier.heightIn(max = OptionsMaxHeight)) {
        itemsIndexed(options) { index, option ->
            val selected = isSelected(option)
            val choice = if (multiSelect) {
                Modifier.toggleable(value = selected, role = Role.Checkbox) { onOption(index) }
            } else {
                Modifier.selectable(selected = selected, role = Role.RadioButton) { onOption(index) }
            }
            ChoiceRow(option.label, choice) {
                if (multiSelect) Checkbox(checked = selected, onCheckedChange = null) else RadioButton(selected = selected, onClick = null)
            }
        }
    }
}

/** A box or a round button of the form, ticked here or on the page. */
@Composable
private fun Tick(field: FormField, name: String, onPress: () -> Unit) {
    if (field.kind == FormFieldKind.RADIO) {
        ChoiceRow(name, Modifier.selectable(selected = field.checked, role = Role.RadioButton, onClick = onPress)) {
            RadioButton(selected = field.checked, onClick = null)
        }
    } else {
        ChoiceRow(name, Modifier.toggleable(value = field.checked, role = Role.Checkbox) { onPress() }) {
            Checkbox(checked = field.checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun ChoiceRow(label: String, modifier: Modifier, control: @Composable () -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        control()
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

/** Back and forth between the fields, and out of them. */
@Composable
private fun Steps(index: Int, count: Int, onStep: (by: Int) -> Unit, onCloseField: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onStep(-1) }, enabled = index > 0) {
            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = stringResource(R.string.feature_tools_form_previous))
        }
        Text(
            text = stringResource(R.string.feature_tools_form_position, index + 1, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = { onStep(1) }, enabled = index < count - 1) {
            Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = stringResource(R.string.feature_tools_form_next))
        }
        Spacer(Modifier.weight(1f))
        QuietButton(text = stringResource(R.string.feature_tools_action_done), onClick = onCloseField)
    }
}

@Composable
private fun FieldName(name: String) {
    Text(text = name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Hint(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private const val MULTI_LINE_ROWS = 3
private const val NEAR_LIMIT = 10
private val OptionsMaxHeight = 220.dp
