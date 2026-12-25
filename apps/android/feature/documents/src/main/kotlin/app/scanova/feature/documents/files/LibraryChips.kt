package app.scanova.feature.documents.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R

/** The parts of the library side by side: everything, favourites, each folder, the trash. */
@Composable
internal fun LibraryChips(
    view: LibraryView,
    folders: List<String>,
    enabled: Boolean,
    onViewChange: (LibraryView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val views = buildList {
        add(LibraryView.All)
        add(LibraryView.Favorites)
        folders.forEach { add(LibraryView.Folder(it)) }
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
                label = {
                    Text(
                        text = libraryViewLabel(option),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = ChipLabelMaxWidth),
                    )
                },
                leadingIcon = libraryViewIcon(option)?.let { icon ->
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
    LibraryView.Trash -> stringResource(R.string.feature_documents_view_trash)
    is LibraryView.Folder -> view.name
}

private fun libraryViewIcon(view: LibraryView): ImageVector? = when (view) {
    LibraryView.All -> null
    LibraryView.Favorites -> Icons.Rounded.Star
    LibraryView.Trash -> Icons.Rounded.Delete
    is LibraryView.Folder -> Icons.Rounded.Folder
}

private val ChipLabelMaxWidth = 160.dp
