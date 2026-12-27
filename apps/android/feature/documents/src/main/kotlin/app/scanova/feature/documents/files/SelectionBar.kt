package app.scanova.feature.documents.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.raisedCardColor
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.designsystem.theme.isLargeText
import app.scanova.feature.documents.R

/** What an open selection can do with the picked documents. */
internal class SelectionActions(
    val onShare: () -> Unit,
    val onMoveToTrash: () -> Unit,
    val onMoveToFolder: () -> Unit,
    val onEditTags: () -> Unit,
    val onRename: () -> Unit,
    val onToggleFavorite: () -> Unit,
    val onSaveToDevice: () -> Unit,
    /** Into the private folder, or out of it when [inPrivate]. */
    val onChangePrivate: () -> Unit,
    val inPrivate: Boolean,
)

/**
 * The contextual bar of an open selection: how many are picked, and what can be done with
 * them. In the trash [actions] is null: what can be done there sits in [TrashSelectionBar].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    allFavorites: Boolean,
    enabled: Boolean,
    onClose: () -> Unit,
    onToggleSelectAll: () -> Unit,
    actions: SelectionActions?,
) {
    TopAppBar(
        title = {
            val selected = pluralStringResource(R.plurals.feature_documents_selected_count, count, count)
            Text(
                // Next to four buttons, large letters leave room for little more than the number.
                text = if (isLargeText()) "$count" else selected,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics {
                    contentDescription = selected
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.feature_documents_selection_close))
            }
        },
        actions = {
            IconButton(onClick = onToggleSelectAll, enabled = enabled) {
                if (allSelected) {
                    Icon(Icons.Rounded.Deselect, contentDescription = stringResource(R.string.feature_documents_deselect_all))
                } else {
                    Icon(Icons.Rounded.SelectAll, contentDescription = stringResource(R.string.feature_documents_select_all))
                }
            }
            if (actions != null) {
                IconButton(onClick = actions.onShare, enabled = enabled) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.feature_documents_share))
                }
                IconButton(onClick = actions.onMoveToTrash, enabled = enabled) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.feature_documents_move_to_trash))
                }
                MoreMenu(allFavorites = allFavorites, enabled = enabled, actions = actions)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}

@Composable
private fun MoreMenu(allFavorites: Boolean, enabled: Boolean, actions: SelectionActions) {
    var expanded by remember { mutableStateOf(false) }

    @Composable
    fun item(label: Int, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = {
            expanded = false
            action()
        },
    )
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.feature_documents_more))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            item(R.string.feature_documents_move_to_folder, Icons.Rounded.Folder, actions.onMoveToFolder)
            item(R.string.feature_documents_edit_tags, Icons.Rounded.Sell, actions.onEditTags)
            item(R.string.feature_documents_rename, Icons.Rounded.DriveFileRenameOutline, actions.onRename)
            if (allFavorites) {
                item(R.string.feature_documents_favorite_remove, Icons.Rounded.StarOutline, actions.onToggleFavorite)
            } else {
                item(R.string.feature_documents_favorite_add, Icons.Rounded.Star, actions.onToggleFavorite)
            }
            item(R.string.feature_documents_save_to_device, Icons.Rounded.SaveAlt, actions.onSaveToDevice)
            if (actions.inPrivate) {
                item(R.string.feature_documents_private_take_out, Icons.Rounded.LockOpen, actions.onChangePrivate)
            } else {
                item(R.string.feature_documents_private_move, Icons.Rounded.Lock, actions.onChangePrivate)
            }
        }
    }
}

/** What can be done with documents picked in the trash. Words, not only icons: one of the two is final. */
@Composable
internal fun TrashSelectionBar(enabled: Boolean, onRestore: () -> Unit, onDeleteForever: () -> Unit) {
    Surface(color = raisedCardColor()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
        ) {
            QuietButton(
                text = stringResource(R.string.feature_documents_delete_forever),
                onClick = onDeleteForever,
                enabled = enabled,
                destructive = true,
            )
            PrimaryButton(
                text = stringResource(R.string.feature_documents_restore),
                onClick = onRestore,
                enabled = enabled,
                icon = Icons.Rounded.RestoreFromTrash,
            )
        }
    }
}

/** The symbol of deleting for good, wherever it is asked about. */
internal val DeleteForeverIcon: ImageVector = Icons.Rounded.DeleteForever
