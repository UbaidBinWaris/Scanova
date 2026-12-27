package app.scanova.core.designsystem.component

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing

/**
 * The one filled button a screen may show. While [loading] it keeps its size,
 * shows a spinner and ignores taps, so a slow request cannot be sent twice.
 * [destructive]: what it does cannot be undone.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    destructive: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.heightIn(min = MinTouchTarget),
        colors = if (destructive) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = LocalContentColor.current,
            )
            Spacer(Modifier.width(Spacing.sm))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(text)
    }
}

/** A visually quieter action that sits next to (never instead of) the primary one. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = MinTouchTarget),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(text)
    }
}

/**
 * Buttons that belong together, over the whole width. They sit next to each other as long as every
 * label fits on one line, and below each other when it does not, as with the phone's largest text:
 * a label never breaks in the middle of a word.
 */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { buttons, constraints ->
        val full = constraints.maxWidth
        val gap = Spacing.md.roundToPx()
        val widths = buttonWidths(buttons.map { it.maxIntrinsicWidth(Constraints.Infinity) }, full, gap)
        val placed = buttons.mapIndexed { index, button ->
            val width = widths?.get(index) ?: full
            button.measure(Constraints(minWidth = width, maxWidth = width))
        }
        val lineGap = Spacing.sm.roundToPx()
        val height = if (widths != null) {
            placed.maxOfOrNull { it.height } ?: 0
        } else {
            placed.sumOf { it.height } + lineGap * (placed.size - 1)
        }
        layout(full, height) {
            var x = 0
            var y = 0
            for (button in placed) {
                button.placeRelative(x, y)
                if (widths != null) x += button.width + gap else y += button.height + lineGap
            }
        }
    }
}

/**
 * How wide buttons that want to be [wanted] wide are in a row of [available]: all the same if that
 * is enough for each, otherwise what each needs and an equal share of the rest. Null: they do not
 * fit next to each other.
 */
internal fun buttonWidths(wanted: List<Int>, available: Int, gap: Int): List<Int>? {
    if (wanted.isEmpty()) return emptyList()
    val room = available - gap * (wanted.size - 1)
    val same = room / wanted.size
    val rest = room - wanted.sum()
    return when {
        wanted.all { it <= same } -> wanted.map { same }
        rest >= 0 -> wanted.map { it + rest / wanted.size }
        else -> null
    }
}

/** Lowest-emphasis action, for "Cancel", "Not now" and similar. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = MinTouchTarget),
        colors = if (destructive) {
            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.textButtonColors()
        },
    ) {
        Text(text)
    }
}
