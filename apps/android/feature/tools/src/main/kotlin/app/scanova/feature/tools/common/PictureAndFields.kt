package app.scanova.feature.tools.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.ContentMaxWidth
import app.scanova.core.designsystem.theme.Spacing

/**
 * A page and what was read on it, together on the screen so the two can be
 * compared: the fields below the page, or beside it where the window is wide.
 */
@Composable
internal fun PictureAndFields(
    picture: @Composable (Modifier) -> Unit,
    fields: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** How much of the height the fields may take before they scroll. */
    fieldsShare: Float = FIELDS_SHARE,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight && maxWidth >= SideBySideWidth) {
            Row(Modifier.fillMaxSize()) {
                picture(Modifier.weight(1f).fillMaxHeight().padding(Spacing.lg))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.weight(1f).widthIn(max = FieldsWidth).fillMaxHeight(),
                ) {
                    Box(Modifier.verticalScroll(rememberScrollState()).padding(Spacing.lg)) { fields() }
                }
            }
        } else {
            val mostForFields = maxHeight * fieldsShare
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                picture(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().heightIn(max = mostForFields),
                ) {
                    Box(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(Spacing.lg),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(Modifier.widthIn(max = ContentMaxWidth)) { fields() }
                    }
                }
            }
        }
    }
}

private const val FIELDS_SHARE = 0.75f
private val SideBySideWidth = 600.dp
private val FieldsWidth = 480.dp
