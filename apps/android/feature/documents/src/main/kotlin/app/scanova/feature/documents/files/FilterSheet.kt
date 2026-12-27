package app.scanova.feature.documents.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.scanova.core.designsystem.component.DayPickerDialog
import app.scanova.core.designsystem.component.PrimaryButton
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.core.ml.insight.DocumentType
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ChipLabel
import app.scanova.feature.documents.common.ChipLabelMaxWidth
import app.scanova.feature.documents.common.ChoiceChips
import app.scanova.feature.documents.common.formatDay
import app.scanova.feature.documents.common.typeLabel
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * Narrows the list down by type, tag and scan date. Every choice counts at once, so the
 * button at the bottom can say how many documents are left; it only closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class) // Material's bottom sheet as a whole is.
@Composable
internal fun FilterSheet(
    filter: DocumentFilter,
    tags: TagsInUse,
    matchCount: Int,
    onChange: (DocumentFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val chosenTag = filter.tag?.let(::tagKey)
    // One tag at a time, a type or an own one; tapping it again takes it back.
    val chooseTag = { tag: String -> onChange(filter.copy(tag = tag.takeIf { tagKey(it) != chosenTag })) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Text(
                text = stringResource(R.string.feature_documents_filter),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            if (tags.types.isNotEmpty()) {
                ChoiceChips(
                    title = stringResource(R.string.feature_documents_filter_type),
                    options = tags.types,
                    selected = DocumentType.fromTag(filter.tag.orEmpty()),
                    label = { typeLabel(it) },
                    onChoose = { type -> type.tag?.let(chooseTag) },
                )
            }
            if (tags.own.isNotEmpty()) {
                ChoiceChips(
                    title = stringResource(R.string.feature_documents_filter_tags),
                    options = tags.own,
                    selected = tags.own.firstOrNull { tagKey(it) == chosenTag },
                    label = { it },
                    onChoose = chooseTag,
                )
            }
            ChoiceChips(
                title = stringResource(R.string.feature_documents_filter_scanned),
                options = ScanPeriod.entries,
                selected = filter.scanned,
                label = { periodLabel(it) },
                onChoose = { onChange(filter.scanned(it)) },
            )
            if (filter.scanned == ScanPeriod.DATES) ChosenDays(filter, onChange)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
        ) {
            QuietButton(
                text = stringResource(R.string.feature_documents_filter_clear),
                onClick = { onChange(DocumentFilter()) },
                enabled = filter.isActive,
            )
            PrimaryButton(
                text = pluralStringResource(R.plurals.feature_documents_filter_show, matchCount, matchCount),
                onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
            )
        }
    }
}

/** The first and the last day; either may stay open. */
@Composable
private fun ChosenDays(filter: DocumentFilter, onChange: (DocumentFilter) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        DayButton(
            label = stringResource(R.string.feature_documents_filter_from),
            day = filter.from,
            onChange = { onChange(filter.copy(from = it)) },
            modifier = Modifier.weight(1f),
        )
        DayButton(
            label = stringResource(R.string.feature_documents_filter_to),
            day = filter.to,
            onChange = { onChange(filter.copy(to = it)) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DayButton(label: String, day: LocalDate?, onChange: (LocalDate?) -> Unit, modifier: Modifier = Modifier) {
    var picking by remember { mutableStateOf(false) }
    val chosen = day?.let(::formatDay) ?: stringResource(R.string.feature_documents_reminder_day_choose)
    Column(modifier = modifier) {
        // As high as its button to remove the day, with or without it: both sides stay level.
        Row(modifier = Modifier.heightIn(min = LabelRowHeight), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (day != null) {
                val remove = stringResource(R.string.feature_documents_filter_remove, "$label $chosen")
                IconButton(onClick = { onChange(null) }) { Icon(Icons.Rounded.Close, contentDescription = remove) }
            }
        }
        SecondaryButton(
            text = chosen,
            onClick = { picking = true },
            icon = Icons.Rounded.Event,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "$label: $chosen" },
        )
    }
    if (picking) {
        DayPickerDialog(
            selected = day,
            onPick = {
                picking = false
                onChange(it)
            },
            onDismiss = { picking = false },
        )
    }
}

/** What the list is filtered by, each part with a way to take it off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActiveFilters(filter: DocumentFilter, enabled: Boolean, onChange: (DocumentFilter) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        filter.tag?.let { tag ->
            RemovableChip(
                label = DocumentType.fromTag(tag)?.let { typeLabel(it) } ?: tag,
                enabled = enabled,
                onRemove = { onChange(filter.copy(tag = null)) },
            )
        }
        if (filter.scanned != ScanPeriod.ANY) {
            RemovableChip(
                label = scannedLabel(filter),
                enabled = enabled,
                onRemove = { onChange(filter.scanned(ScanPeriod.ANY)) },
            )
        }
    }
}

@Composable
private fun RemovableChip(label: String, enabled: Boolean, onRemove: () -> Unit) {
    val description = stringResource(R.string.feature_documents_filter_remove, label)
    InputChip(
        selected = true,
        enabled = enabled,
        onClick = onRemove,
        label = { ChipLabel(label, maxWidth = ChipLabelMaxWidth * 2) },
        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(InputChipDefaults.IconSize)) },
        modifier = Modifier.semantics { contentDescription = description },
    )
}

/** "Last 30 days", or for chosen days "1 Nov 2026 – 30 Nov 2026". */
@Composable
private fun scannedLabel(filter: DocumentFilter): String {
    if (filter.scanned != ScanPeriod.DATES) return periodLabel(filter.scanned)
    val (from, to) = filter.days(LocalDate.now())
    return when {
        from != null && to != null -> stringResource(R.string.feature_documents_filter_between, formatDay(from), formatDay(to))
        from != null -> stringResource(R.string.feature_documents_filter_since, formatDay(from))
        to != null -> stringResource(R.string.feature_documents_filter_until, formatDay(to))
        else -> periodLabel(filter.scanned)
    }
}

@Composable
private fun periodLabel(period: ScanPeriod): String = stringResource(
    when (period) {
        ScanPeriod.ANY -> R.string.feature_documents_filter_any_time
        ScanPeriod.WEEK -> R.string.feature_documents_filter_week
        ScanPeriod.MONTH -> R.string.feature_documents_filter_month
        ScanPeriod.THIS_YEAR -> R.string.feature_documents_filter_this_year
        ScanPeriod.LAST_YEAR -> R.string.feature_documents_filter_last_year
        ScanPeriod.DATES -> R.string.feature_documents_filter_dates
    },
)

private val LabelRowHeight = 48.dp
