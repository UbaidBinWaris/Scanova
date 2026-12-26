package app.scanova.core.data.reminders

import app.scanova.core.data.model.Reminder
import app.scanova.core.data.model.ReminderKind
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** How early the phone may first remind, in days. It always does so on the day itself too. */
val REMINDER_DAYS_BEFORE: List<Int> = listOf(0, 1, 3, 7, 30)

/** A bill needs a few days to be paid; a passport weeks to be renewed. */
fun usualDaysBefore(kind: ReminderKind): Int = when (kind) {
    ReminderKind.DUE -> 3
    ReminderKind.EXPIRY -> 30
    ReminderKind.OTHER -> 0
}

/** How close the day of a reminder is. */
enum class ReminderState { LATER, SOON, TODAY, PAST }

fun Reminder.stateOn(today: LocalDate): ReminderState = when {
    date == today -> ReminderState.TODAY
    date < today -> ReminderState.PAST
    date.minusDays(daysBefore.toLong()) <= today -> ReminderState.SOON
    else -> ReminderState.LATER
}

/** A reminder and what this phone already did about it. */
internal data class StoredReminder(
    val documentId: String,
    val reminder: Reminder,
    /** The last day this phone reminded, or the day the reminder was set here. */
    val toldOn: LocalDate?,
)

/** What to do now, and when to look again. */
internal data class ReminderPlan(
    /** Documents to remind of right now. */
    val tell: List<String>,
    /** When the next reminder is due; null when there is none ahead. */
    val wakeAt: ZonedDateTime?,
)

/**
 * When the phone speaks up. A reminder has up to two days on which it does: the early
 * warning and the day itself, both at nine in the morning. A phone that was off, or got the
 * reminder late from another device, catches up during the day, never at night, and only for
 * a week: after that the news is old.
 */
internal object ReminderRules {
    val MORNING: LocalTime = LocalTime.of(9, 0)
    val EVENING: LocalTime = LocalTime.of(21, 0)
    private const val CATCH_UP_DAYS = 7L

    /** [canNotify] is false while notifications are switched off: then nothing counts as told. */
    fun plan(reminders: Collection<StoredReminder>, now: ZonedDateTime, canNotify: Boolean): ReminderPlan {
        val today = now.toLocalDate()
        val time = now.toLocalTime()
        val quiet = time < MORNING || time >= EVENING
        val waiting = reminders.filter { it.isWaiting(today) }
        val ahead = reminders.flatMap { it.reminder.days() }.filter { it > today }.minOrNull()
        val morning = if (time < MORNING) today else today.plusDays(1)
        val wakeOn = listOfNotNull(ahead, morning.takeIf { quiet && canNotify && waiting.isNotEmpty() }).minOrNull()
        return ReminderPlan(
            tell = if (quiet || !canNotify) emptyList() else waiting.map { it.documentId },
            wakeAt = wakeOn?.atTime(MORNING)?.atZone(now.zone),
        )
    }

    /** Whether one of its days has come that this phone has not reminded of yet. */
    private fun StoredReminder.isWaiting(today: LocalDate): Boolean {
        val latest = reminder.days().filter { it <= today }.maxOrNull() ?: return false
        return latest >= today.minusDays(CATCH_UP_DAYS) && (toldOn == null || latest > toldOn)
    }

    private fun Reminder.days(): List<LocalDate> = listOf(date.minusDays(daysBefore.toLong()), date).distinct()
}
