package app.scanova.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.Spacing

/**
 * [ScanovaBottomBar] for a wide window: the Scan button at the top, the
 * destinations below it. At the side it takes nothing from the height, which a
 * phone on its side has the least of. Handles the insets on its own side itself.
 */
@Composable
fun ScanovaSideBar(
    items: List<NavigationItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    scanIcon: ImageVector,
    scanLabel: String,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row {
            Column(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                    .width(SideBarWidth),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ScanButton(
                    icon = scanIcon,
                    label = scanLabel,
                    onClick = onScan,
                    modifier = Modifier.padding(vertical = Spacing.sm),
                )
                // In the middle of the height that is left; scrolls where that is not enough (large text).
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    items.forEachIndexed { index, item ->
                        NavigationTab(
                            item = item,
                            selected = index == selectedIndex,
                            onClick = { onSelect(index) },
                            modifier = Modifier.width(SideBarWidth),
                        )
                    }
                }
            }
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

private val SideBarWidth = 80.dp
