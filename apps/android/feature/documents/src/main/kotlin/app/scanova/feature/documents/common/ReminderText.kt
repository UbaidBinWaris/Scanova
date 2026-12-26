package app.scanova.feature.documents.common

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import app.scanova.core.data.reminders.ReminderState
import app.scanova.core.data.reminders.stateOn
import app.scanova.core.designsystem.component.BadgeTone
import app.scanova.core.designsystem.component.StatusBadge
import app.scanova.core.designsystem.theme.Accent
import app.scanova.core.designsystem.theme.ScanovaThemeInfo
import app.scanova.feature.documents.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** "Due 12 Jan 2027", "Expires tomorrow", "Was due 3 Dec 2026". Also the text of the notification. */
fun reminderText(resources: Resources, reminder: Reminder, today: LocalDate): String {
    val words = when (reminder.kind) {
        ReminderKind.DUE -> DUE_WORDS
        ReminderKind.EXPIRY -> EXPIRY_WORDS
        ReminderKind.OTHER -> OTHER_WORDS
    }
    return when (ChronoUnit.DAYS.between(today, reminder.date)) {
        0L -> resources.getString(words.today)
        1L -> resources.getString(words.tomorrow)
        else -> resources.getString(if (reminder.date < today) words.past else words.ahead, formatDay(reminder.date))
    }
}

/** "in 17 days", "yesterday", "5 days ago"; null for the days whose words already say it. */
fun reminderDistance(resources: Resources, reminder: Reminder, today: LocalDate): String? {
    val days = ChronoUnit.DAYS.between(today, reminder.date).toInt()
    return when {
        days == 0 || days == 1 -> null
        days == -1 -> resources.getString(R.string.feature_documents_reminder_yesterday)
        days > 0 -> resources.getQuantityString(R.plurals.feature_documents_reminder_in_days, days, days)
        else -> resources.getQuantityString(R.plurals.feature_documents_reminder_days_ago, abs(days), abs(days))
    }
}

/** Both together: "Due 12 Jan 2027 · in 17 days". */
fun reminderLine(resources: Resources, reminder: Reminder, today: LocalDate): String {
    val text = reminderText(resources, reminder, today)
    val distance = reminderDistance(resources, reminder, today) ?: return text
    return resources.getString(R.string.feature_documents_item_details, text, distance)
}

/** A calendar day in the phone's own format and language. */
internal fun formatDay(day: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)

/** Today, looked up again whenever the user comes back to the app: it may have been open since yesterday. */
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose {}
    }
    return today
}

/** The reminder of a document as a badge; its colour says how close the day is, its words say so too. */
@Composable
internal fun ReminderBadge(reminder: Reminder, modifier: Modifier = Modifier) {
    val today = rememberToday()
    val state = reminder.stateOn(today)
    StatusBadge(
        label = reminderText(LocalResources.current, reminder, today),
        icon = if (state == ReminderState.LATER) Icons.Rounded.Notifications else Icons.Rounded.NotificationsActive,
        tone = when (state) {
            ReminderState.LATER -> BadgeTone.Neutral
            ReminderState.SOON, ReminderState.TODAY -> BadgeTone.Caution
            ReminderState.PAST -> BadgeTone.Critical
        },
        modifier = modifier,
    )
}

/** Amber when it is time, red when the day has passed; the words next to it say the same. */
@Composable
internal fun reminderTint(state: ReminderState): Color = when (state) {
    ReminderState.LATER -> MaterialTheme.colorScheme.onSurfaceVariant
    ReminderState.SOON, ReminderState.TODAY -> Accent.AMBER.content(ScanovaThemeInfo.isDark)
    ReminderState.PAST -> MaterialTheme.colorScheme.error
}

private class ReminderWords(val ahead: Int, val today: Int, val tomorrow: Int, val past: Int)

private val DUE_WORDS = ReminderWords(
    ahead = R.string.feature_documents_reminder_due,
    today = R.string.feature_documents_reminder_due_today,
    tomorrow = R.string.feature_documents_reminder_due_tomorrow,
    past = R.string.feature_documents_reminder_due_past,
)
private val EXPIRY_WORDS = ReminderWords(
    ahead = R.string.feature_documents_reminder_expires,
    today = R.string.feature_documents_reminder_expires_today,
    tomorrow = R.string.feature_documents_reminder_expires_tomorrow,
    past = R.string.feature_documents_reminder_expired,
)
private val OTHER_WORDS = ReminderWords(
    ahead = R.string.feature_documents_reminder_other,
    today = R.string.feature_documents_reminder_other_today,
    tomorrow = R.string.feature_documents_reminder_other_tomorrow,
    past = R.string.feature_documents_reminder_other,
)
