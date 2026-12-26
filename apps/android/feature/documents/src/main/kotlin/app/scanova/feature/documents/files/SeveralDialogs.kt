package app.scanova.feature.documents.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import app.scanova.core.data.documents.MAX_TAG_LENGTH
import app.scanova.core.data.documents.MAX_TITLE_LENGTH
import app.scanova.core.data.model.Document
import app.scanova.core.data.util.normalizeTags
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.ScanovaTextField
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ChipLabel
import app.scanova.feature.documents.common.ChoiceChips
import app.scanova.feature.documents.common.TypingDialog

/** Puts tags on several documents, or takes them off. A tag nobody touches stays where it is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagSeveralDialog(documents: List<Document>, onSave: (TagChange) -> Unit, onDismiss: () -> Unit) {
    val before = remember(documents) { sharedTags(documents) }
    var typed by rememberSaveable { mutableStateOf("") }
    // What the user decided: on all of them, or on none. New tags are on all of them from the start.
    var onAll by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var onNone by rememberSaveable { mutableStateOf(emptyList<String>()) }

    val entered = normalizeTags(typed.split(',', '\n', ';'))
    val tooLong = entered.any { it.length > MAX_TAG_LENGTH }
    // What is typed counts as chosen, whether or not "Add tag" was tapped.
    val change = TagChange(
        add = normalizeTags(onAll + entered),
        remove = onNone.filter { tag -> entered.none { tagKey(it) == tagKey(tag) } },
    )
    val addTyped = {
        if (!tooLong) {
            onAll = change.add
            onNone = change.remove
            typed = ""
        }
    }
    val used = before.map { it.tag }
    val tags = used + onAll.filter { tag -> used.none { tagKey(it) == tagKey(tag) } }
    val stateOf = { tag: String ->
        when {
            onAll.any { tagKey(it) == tagKey(tag) } -> ToggleableState.On
            tag in onNone -> ToggleableState.Off
            before.any { it.tag == tag && it.onAll } -> ToggleableState.On
            else -> ToggleableState.Indeterminate
        }
    }
    val toggle = { tag: String ->
        val turnOff = stateOf(tag) == ToggleableState.On
        onAll = onAll.filter { tagKey(it) != tagKey(tag) } + if (turnOff) emptyList() else listOf(tag)
        // A new tag that is taken back is simply forgotten.
        onNone = onNone - tag + if (turnOff && tag in used) listOf(tag) else emptyList()
    }

    TypingDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.feature_documents_tags_several_title, documents.size, documents.size)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (tags.isNotEmpty()) {
                    Text(stringResource(R.string.feature_documents_tags_several_hint))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        tags.forEach { tag -> SharedTagChip(tag, stateOf(tag), onClick = { toggle(tag) }) }
                    }
                }
                ScanovaTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = stringResource(R.string.feature_documents_tags_new),
                    supportingText = stringResource(R.string.feature_documents_tags_hint),
                    errorText = stringResource(R.string.feature_documents_tags_too_long, MAX_TAG_LENGTH).takeIf { tooLong },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addTyped() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (entered.isNotEmpty()) {
                    QuietButton(
                        text = stringResource(R.string.feature_documents_tags_add),
                        onClick = addTyped,
                        enabled = !tooLong,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_tags_save),
                onClick = { onSave(change) },
                enabled = !tooLong && (change.add.isNotEmpty() || change.remove.isNotEmpty()),
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

/** A tag that is on all of the documents (tick), on some of them (dash), or on none. */
@Composable
private fun SharedTagChip(tag: String, state: ToggleableState, onClick: () -> Unit) {
    FilterChip(
        selected = state == ToggleableState.On,
        onClick = onClick,
        label = {
            ChipLabel(if (state == ToggleableState.Indeterminate) stringResource(R.string.feature_documents_tags_on_some, tag) else tag)
        },
        leadingIcon = when (state) {
            ToggleableState.On -> Icons.Rounded.Check
            ToggleableState.Indeterminate -> Icons.Rounded.Remove
            ToggleableState.Off -> null
        }?.let { icon -> { Icon(icon, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) } },
        modifier = Modifier.semantics { toggleableState = state },
    )
}

/** Renames several documents together, and shows which one gets which title first. */
@Composable
internal fun RenameSeveralDialog(documents: List<Document>, onSave: (List<NewTitle>) -> Unit, onDismiss: () -> Unit) {
    val single = documents.singleOrNull()
    var mode by rememberSaveable { mutableStateOf(RenameMode.NUMBER) }
    // One document is simply renamed, starting from the title it has.
    var words by rememberSaveable { mutableStateOf(single?.title.orEmpty()) }
    val titles = remember(documents, mode, words) { planTitles(documents, mode, words) }
    val count = documents.size
    TypingDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.feature_documents_rename_several_title, count, count)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                if (single == null) RenameModes(mode, onChoose = { mode = it })
                ScanovaTextField(
                    value = words,
                    onValueChange = { words = it.take(MAX_TITLE_LENGTH) },
                    label = stringResource(
                        if (mode == RenameMode.NUMBER) R.string.feature_documents_rename_name else R.string.feature_documents_rename_prefix,
                    ),
                    supportingText = when {
                        single != null -> null
                        mode == RenameMode.NUMBER -> stringResource(R.string.feature_documents_rename_numbered_hint)
                        else -> stringResource(R.string.feature_documents_rename_prefix_hint)
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (single == null && titles.isNotEmpty()) TitlePreview(titles, numbered = mode == RenameMode.NUMBER)
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_rename),
                onClick = { onSave(titles) },
                enabled = titles.isNotEmpty(),
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

@Composable
private fun RenameModes(mode: RenameMode, onChoose: (RenameMode) -> Unit) {
    ChoiceChips(
        title = stringResource(R.string.feature_documents_rename_how),
        options = RenameMode.entries,
        selected = mode,
        label = {
            stringResource(
                if (it == RenameMode.NUMBER) R.string.feature_documents_rename_numbered else R.string.feature_documents_rename_prefix,
            )
        },
        onChoose = onChoose,
    )
}

/** The first new titles, each over the one it replaces. */
@Composable
private fun TitlePreview(titles: List<NewTitle>, numbered: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(modifier = Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                text = stringResource(
                    if (numbered) R.string.feature_documents_rename_preview_numbered else R.string.feature_documents_rename_preview,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = quiet,
            )
            titles.take(PREVIEW_COUNT).forEach { (_, title, before) ->
                val was = stringResource(R.string.feature_documents_rename_was, before)
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = before,
                        style = MaterialTheme.typography.bodySmall,
                        color = quiet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { contentDescription = was },
                    )
                }
            }
            val more = titles.size - PREVIEW_COUNT
            if (more > 0) {
                Text(
                    text = pluralStringResource(R.plurals.feature_documents_rename_more, more, more),
                    style = MaterialTheme.typography.bodySmall,
                    color = quiet,
                )
            }
        }
    }
}

private const val PREVIEW_COUNT = 3
