package app.scanova.feature.documents.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.scanova.core.designsystem.theme.Spacing

/**
 * A question with its possible answers side by side, wrapping onto more lines when they
 * do not fit. One answer at a time; whether tapping the chosen one again takes it back is
 * up to [onChoose].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceChips(
    title: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldTitle(title)
        FlowRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            options.forEach { option ->
                val chosen = option == selected
                FilterChip(
                    selected = chosen,
                    onClick = { onChoose(option) },
                    label = { ChipLabel(label(option)) },
                    // Not by colour alone.
                    leadingIcon = if (chosen) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }
    }
}

/** The small title over a group of choices in a dialog or sheet. */
@Composable
internal fun FieldTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * The words on a chip. What is too long goes on a second line before it is cut: with large text
 * the end of the words may be all that tells two chips apart.
 */
@Composable
internal fun ChipLabel(text: String, maxLines: Int = 2, maxWidth: TextUnit = ChipLabelMaxWidth) {
    Text(
        text = text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = with(LocalDensity.current) { maxWidth.toDp() })
            .padding(vertical = Spacing.xs),
    )
}

/** Two chips still fit beside each other. Grows with the text size. */
internal val ChipLabelMaxWidth = 160.sp
