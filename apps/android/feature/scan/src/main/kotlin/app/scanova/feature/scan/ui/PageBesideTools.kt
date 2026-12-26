package app.scanova.feature.scan.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.designsystem.theme.fitsSideBar
import app.scanova.core.designsystem.theme.isLow
import app.scanova.core.designsystem.theme.windowSize

/**
 * Whether a page's tools stand beside it rather than under it: in a window wider
 * than high, such as a phone on its side, tools under the page would leave it a strip.
 */
@Composable
internal fun toolsFitBeside(): Boolean = windowSize().let { it.width > it.height && it.fitsSideBar }

/**
 * A page at the full height of the window and its tools in a panel beside it:
 * [tabs] stay in place, everything under them scrolls. The [strip] of pages runs
 * under the page, or ends the panel where the window is too low for that.
 */
@Composable
internal fun PageBesideTools(
    page: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    tabs: (@Composable () -> Unit)? = null,
    strip: (@Composable () -> Unit)? = null,
    tools: @Composable ColumnScope.() -> Unit,
) {
    val window = windowSize()
    Row(modifier = modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            page(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = Spacing.sm),
            )
            if (!window.isLow) strip?.invoke()
        }
        Column(
            modifier = Modifier
                .width((window.width * PANEL_SHARE).coerceIn(PANEL_MIN_WIDTH, PANEL_MAX_WIDTH))
                .fillMaxHeight(),
        ) {
            tabs?.invoke()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = Spacing.sm),
            ) {
                tools()
                if (window.isLow) strip?.invoke()
            }
        }
    }
}

private const val PANEL_SHARE = 0.42f
private val PANEL_MIN_WIDTH = 300.dp
private val PANEL_MAX_WIDTH = 400.dp
