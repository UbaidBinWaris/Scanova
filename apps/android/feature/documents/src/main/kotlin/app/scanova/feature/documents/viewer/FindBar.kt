package app.scanova.feature.documents.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R

/** While finding words: how many there are, and the way to the next and the previous one. Sits on the keyboard. */
@Composable
internal fun FindBar(find: FindState, pageCount: Int, onStep: (by: Int) -> Unit) {
    val canStep = find.places.isNotEmpty()
    Surface(color = raisedCardColor()) {
        Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BarHeight)
                    .padding(start = Spacing.lg, end = Spacing.sm),
            ) {
                Text(
                    text = findStatus(find, pageCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        // Read out once the search is over, not for every page on the way.
                        .semantics { if (find.pagesRead == null && !find.isBlank) liveRegion = LiveRegionMode.Polite },
                )
                IconButton(onClick = { onStep(-1) }, enabled = canStep) {
                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.feature_documents_find_previous))
                }
                IconButton(onClick = { onStep(1) }, enabled = canStep) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.feature_documents_find_next))
                }
            }
        }
    }
}

@Composable
private fun findStatus(find: FindState, pageCount: Int): String = when {
    find.isBlank -> stringResource(R.string.feature_documents_find_hint)
    find.places.isNotEmpty() -> stringResource(
        if (find.pagesRead == null) R.string.feature_documents_find_position else R.string.feature_documents_find_position_so_far,
        find.position + 1,
        find.places.size,
    )
    find.pagesRead != null ->
        stringResource(R.string.feature_documents_find_reading, (find.pagesRead + 1).coerceAtMost(pageCount), pageCount)
    find.anyText -> stringResource(R.string.feature_documents_find_nothing)
    else -> stringResource(R.string.feature_documents_find_no_text)
}

private val BarHeight = 56.dp
