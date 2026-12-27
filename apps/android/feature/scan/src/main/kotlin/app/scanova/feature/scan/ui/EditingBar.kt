package app.scanova.feature.scan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.scan.R

/** What is needed now and then: an entry of the "More" menu of an [EditingBar]. */
internal data class MoreAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    /** For something that is on or off; null for a plain action. */
    val checked: Boolean? = null,
)

/**
 * The one row of tools under a page that is being edited: the few used all the
 * time ([tools]), and everything else behind "More". Nothing else is on screen
 * until a tool opens its panel.
 */
@Composable
internal fun EditingBar(more: List<MoreAction>, enabled: Boolean, modifier: Modifier = Modifier, tools: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        ToolRow(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(vertical = Spacing.sm),
            arrangement = Arrangement.SpaceEvenly,
        ) {
            tools()
            MoreTools(more, enabled)
        }
    }
}

/** The "More" entries for page [number] of [total] that the review and the editor have in common. [onDelete] is null where the page has to stay. */
@Composable
internal fun pageActions(
    number: Int,
    total: Int,
    onTurnLeft: () -> Unit,
    onMove: (by: Int) -> Unit,
    onLookToAll: () -> Unit,
    onDelete: (() -> Unit)?,
): List<MoreAction> = buildList {
    add(MoreAction(stringResource(R.string.feature_scan_rotate_left_description, number), Icons.AutoMirrored.Rounded.RotateLeft, onTurnLeft))
    if (total > 1) {
        add(MoreAction(stringResource(R.string.feature_scan_look_apply_all), Icons.Rounded.PhotoFilter, onLookToAll))
    }
    if (number > 1) {
        add(MoreAction(stringResource(R.string.feature_scan_move_page_earlier, number), Icons.AutoMirrored.Rounded.ArrowBack, { onMove(-1) }))
    }
    if (number < total) {
        add(MoreAction(stringResource(R.string.feature_scan_move_page_later, number), Icons.AutoMirrored.Rounded.ArrowForward, { onMove(1) }))
    }
    if (onDelete != null) {
        add(MoreAction(stringResource(R.string.feature_scan_review_delete, number), Icons.Rounded.Delete, onDelete, destructive = true))
    }
}

@Composable
private fun MoreTools(actions: List<MoreAction>, enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(
            icon = Icons.Rounded.MoreHoriz,
            label = stringResource(R.string.feature_scan_tool_more),
            description = stringResource(R.string.feature_scan_tool_more_description),
            enabled = enabled,
            onClick = { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action -> MoreItem(action, onDone = { open = false }) }
        }
    }
}

@Composable
private fun MoreItem(action: MoreAction, onDone: () -> Unit) {
    val color = if (action.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(action.label) },
        leadingIcon = { Icon(action.icon, contentDescription = null) },
        trailingIcon = if (action.checked == true) ({ Icon(Icons.Rounded.Check, contentDescription = null) }) else null,
        onClick = {
            onDone()
            action.onClick()
        },
        enabled = action.enabled,
        colors = MenuDefaults.itemColors(
            textColor = color,
            leadingIconColor = if (action.destructive) color else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = if (action.checked == null) {
            Modifier
        } else {
            Modifier.semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(action.checked)
            }
        },
    )
}
