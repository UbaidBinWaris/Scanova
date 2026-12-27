package app.scanova.feature.documents.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ChipLabel

/** The parts of the library side by side: everything, favourites, reminders once there are any, each folder, the private one, the trash. */
@Composable
internal fun LibraryChips(
    view: LibraryView,
    folders: List<String>,
    hasReminders: Boolean,
    privateIsOpen: Boolean,
    enabled: Boolean,
    onViewChange: (LibraryView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val views = buildList {
        add(LibraryView.All)
        add(LibraryView.Favorites)
        if (hasReminders || view == LibraryView.Reminders) add(LibraryView.Reminders)
        folders.forEach { add(LibraryView.Folder(it)) }
        add(LibraryView.Private)
        add(LibraryView.Trash)
    }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        contentPadding = PaddingValues(horizontal = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        items(views, key = LibraryView::save) { option ->
            FilterChip(
                selected = option == view,
                enabled = enabled,
                onClick = { onViewChange(option) },
                label = { ChipLabel(libraryViewLabel(option), maxLines = 1) },
                leadingIcon = libraryViewIcon(option, privateIsOpen)?.let { icon ->
                    { Icon(icon, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                },
            )
        }
    }
}

@Composable
internal fun libraryViewLabel(view: LibraryView): String = when (view) {
    LibraryView.All -> stringResource(R.string.feature_documents_view_all)
    LibraryView.Favorites -> stringResource(R.string.feature_documents_view_favorites)
    LibraryView.Reminders -> stringResource(R.string.feature_documents_view_reminders)
    LibraryView.Private -> stringResource(R.string.feature_documents_view_private)
    LibraryView.Trash -> stringResource(R.string.feature_documents_view_trash)
    is LibraryView.Folder -> view.name
}

private fun libraryViewIcon(view: LibraryView, privateIsOpen: Boolean): ImageVector? = when (view) {
    LibraryView.All -> null
    LibraryView.Favorites -> Icons.Rounded.Star
    LibraryView.Reminders -> Icons.Rounded.Notifications
    LibraryView.Private -> if (privateIsOpen) Icons.Rounded.LockOpen else Icons.Rounded.Lock
    LibraryView.Trash -> Icons.Rounded.Delete
    is LibraryView.Folder -> Icons.Rounded.Folder
}

