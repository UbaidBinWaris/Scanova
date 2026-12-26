package app.scanova.feature.documents.viewer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.scanova.core.data.documents.MAX_NOTE_LENGTH
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.TypingDialog

/** The document's note to read and change. Saving it empty removes it. */
@Composable
internal fun NoteDialog(note: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(note) }
    TypingDialog(
        // Only with a button: a tap beside the dialog must not throw away what was typed.
        onDismissRequest = { if (text == note) onDismiss() },
        title = { Text(stringResource(if (note.isEmpty()) R.string.feature_documents_note_add else R.string.feature_documents_note_edit)) },
        text = {
            ScanovaTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NOTE_LENGTH) },
                label = stringResource(R.string.feature_documents_note),
                // The limit only matters once it is near.
                supportingText = if (text.length < MAX_NOTE_LENGTH - LIMIT_NEAR) {
                    stringResource(R.string.feature_documents_note_hint)
                } else {
                    stringResource(R.string.feature_documents_note_length, text.length, MAX_NOTE_LENGTH)
                },
                singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = NoteMinHeight, max = NoteMaxHeight),
            )
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_note_save),
                onClick = { onSave(text) },
                enabled = text != note,
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

private const val LIMIT_NEAR = 200
private val NoteMinHeight = 144.dp
private val NoteMaxHeight = 320.dp
