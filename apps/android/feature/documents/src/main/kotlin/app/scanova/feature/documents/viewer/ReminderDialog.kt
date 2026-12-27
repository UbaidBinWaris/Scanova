package app.scanova.feature.documents.viewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.reminders.REMINDER_DAYS_BEFORE
import app.scanova.core.data.reminders.usualDaysBefore
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.DayPickerDialog
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.core.designsystem.component.SecondaryButton
import app.scanova.core.designsystem.theme.Spacing
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.ChoiceChips
import app.scanova.feature.documents.common.FieldTitle
import app.scanova.feature.documents.common.formatDay
import app.scanova.feature.documents.common.rememberToday
import java.time.LocalDate

/**
 * Sets a reminder: what for, on which day, and how early.
 *
 * @param initial what the form starts with: the reminder to change, or one the phone suggests; null: empty.
 * @param isNew false when the document has a reminder already.
 */
@Composable
internal fun ReminderDialog(initial: Reminder?, isNew: Boolean, onSave: (Reminder) -> Unit, onDismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(initial?.kind ?: ReminderKind.DUE) }
    var day by rememberSaveable { mutableStateOf(initial?.date) }
    var daysBefore by rememberSaveable { mutableIntStateOf(initial?.daysBefore ?: usualDaysBefore(ReminderKind.DUE)) }
    var pickingDay by rememberSaveable { mutableStateOf(false) }
    val today = rememberToday()
    val chosen = day
    val passed = chosen != null && chosen < today

    if (pickingDay) {
        DayPickerDialog(
            selected = chosen,
            earliest = today,
            onPick = {
                day = it
                pickingDay = false
            },
            onDismiss = { pickingDay = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (isNew) R.string.feature_documents_reminder_add else R.string.feature_documents_reminder_change))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                ChoiceChips(
                    title = stringResource(R.string.feature_documents_reminder_kind),
                    options = ReminderKind.entries,
                    selected = kind,
                    label = { kindLabel(it) },
                    onChoose = { next ->
                        // Moves along with the kind until the user has chosen a time themselves.
                        if (daysBefore == usualDaysBefore(kind)) daysBefore = usualDaysBefore(next)
                        kind = next
                    },
                )
                DayField(day = chosen, passed = passed, onClick = { pickingDay = true })
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    ChoiceChips(
                        title = stringResource(R.string.feature_documents_reminder_before),
                        // A number of days set elsewhere that is not one of the usual ones stays as it is.
                        options = (REMINDER_DAYS_BEFORE + daysBefore).distinct(),
                        selected = daysBefore,
                        label = { daysBeforeLabel(it) },
                        onChoose = { daysBefore = it },
                    )
                    Text(
                        text = stringResource(
                            if (daysBefore == 0) {
                                R.string.feature_documents_reminder_on_day_hint
                            } else {
                                R.string.feature_documents_reminder_before_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_reminder_save),
                onClick = { chosen?.let { onSave(Reminder(it, kind, daysBefore)) } },
                enabled = chosen != null && !passed,
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}

@Composable
private fun DayField(day: LocalDate?, passed: Boolean, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldTitle(stringResource(R.string.feature_documents_reminder_day))
        SecondaryButton(
            text = day?.let(::formatDay) ?: stringResource(R.string.feature_documents_reminder_day_choose),
            onClick = onClick,
            icon = Icons.Rounded.Event,
            modifier = Modifier.fillMaxWidth(),
        )
        if (passed) {
            Text(
                text = stringResource(R.string.feature_documents_reminder_day_passed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun kindLabel(kind: ReminderKind): String = stringResource(
    when (kind) {
        ReminderKind.DUE -> R.string.feature_documents_reminder_kind_due
        ReminderKind.EXPIRY -> R.string.feature_documents_reminder_kind_expiry
        ReminderKind.OTHER -> R.string.feature_documents_reminder_kind_other
    },
)

@Composable
private fun daysBeforeLabel(days: Int): String = when (days) {
    0 -> stringResource(R.string.feature_documents_reminder_before_none)
    DAYS_IN_WEEK -> stringResource(R.string.feature_documents_reminder_before_week)
    DAYS_IN_MONTH -> stringResource(R.string.feature_documents_reminder_before_month)
    else -> pluralStringResource(R.plurals.feature_documents_reminder_before_days, days, days)
}

private const val DAYS_IN_WEEK = 7
private const val DAYS_IN_MONTH = 30
