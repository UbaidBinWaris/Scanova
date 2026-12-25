package app.scanova.feature.documents.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.scanova.core.data.documents.MAX_FOLDER_LENGTH
import app.scanova.core.data.documents.isSameFolder
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.theme.MinTouchTarget
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R

/**
 * Files documents in a folder: one tap on an existing one, or a new one typed here.
 *
 * @param current the folder they are in now (empty: none); null when several documents differ.
 * @param onChoose gets the folder's name; empty takes the documents out of their folder.
 */
@Composable
internal fun FolderDialog(
    folders: List<String>,
    current: String?,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    val create = { if (name.isNotBlank()) onChoose(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feature_documents_folder_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (folders.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = FolderListMaxHeight)
                            .selectableGroup(),
                    ) {
                        item(key = "") {
                            FolderRow(
                                name = "",
                                selected = current == "",
                                onClick = { onChoose("") },
                            )
                        }
                        items(folders, key = { it }) { folder ->
                            FolderRow(
                                name = folder,
                                selected = current != null && isSameFolder(current, folder),
                                onClick = { onChoose(folder) },
                            )
                        }
                    }
                }
                ScanovaTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_FOLDER_LENGTH) },
                    label = stringResource(R.string.feature_documents_folder_new),
                    supportingText = stringResource(R.string.feature_documents_folder_new_hint),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { create() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_folder_create),
                onClick = { create() },
                enabled = name.isNotBlank(),
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

@Composable
private fun FolderRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = MinTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(if (name.isEmpty()) Icons.Rounded.FolderOff else Icons.Rounded.Folder, contentDescription = null)
        Text(
            text = name.ifEmpty { stringResource(R.string.feature_documents_folder_none) },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

/** Five rows; more scroll. */
private val FolderListMaxHeight = 240.dp
