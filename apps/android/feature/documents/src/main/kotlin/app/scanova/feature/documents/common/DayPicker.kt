package app.scanova.feature.documents.common

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.scanova.core.designsystem.R as DesignR
import app.scanova.core.designsystem.component.QuietButton
import app.scanova.feature.documents.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The system's calendar to pick one day from.
 *
 * @param selected the day marked when it opens; null: none, and it opens on this month.
 * @param earliest days before this one cannot be picked; null: any day.
 */
@OptIn(ExperimentalMaterial3Api::class) // Material's date picker as a whole is.
@Composable
internal fun DayPickerDialog(
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    earliest: LocalDate? = null,
) {
    val selectable = remember(earliest) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = earliest == null || utcTimeMillis.toDay() >= earliest

            override fun isSelectableYear(year: Int): Boolean = earliest == null || year >= earliest.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected?.takeIf { earliest == null || it >= earliest }?.toMillis(),
        initialDisplayedMonthMillis = (selected ?: LocalDate.now()).toMillis(),
        yearRange = YEARS,
        selectableDates = selectable,
    )
    val day = state.selectedDateMillis?.toDay()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.feature_documents_day_confirm),
                onClick = { day?.let(onPick) },
                enabled = day != null && selectable.isSelectableDate(day.toMillis()),
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(DesignR.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    ) {
        // Taller than a phone held sideways.
        DatePicker(state = state, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

// The picker counts days in UTC, whatever the phone's time zone.
private fun LocalDate.toMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** Wide enough for old papers and for a passport that lasts ten years. */
private val YEARS = 1950..2100
