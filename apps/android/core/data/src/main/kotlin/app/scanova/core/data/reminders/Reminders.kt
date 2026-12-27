package app.scanova.core.data.reminders

import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.util.TimeSource
import app.scanova.core.data.documents.reminder
import app.scanova.core.data.documents.toDomain
import app.scanova.core.data.model.Document
import app.scanova.core.data.util.parseDayOrNull
import app.scanova.core.database.dao.ReminderDao
import java.time.Duration
import java.time.ZoneId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shows reminders outside the app. The app implements it: it owns the notification's icon and what a tap opens. */
interface ReminderNotifier {
    /** False while the user has not allowed notifications, or switched them off. */
    fun canNotify(): Boolean

    /**
     * Reminds of [document], which has a reminder. One document shows one notification at most.
     * [discreet]: say what is due, but not on which document.
     */
    fun show(document: Document, discreet: Boolean)

    /** Takes back what is shown for any document not in [documentIds]. */
    fun withdrawExcept(documentIds: Set<String>)

    /** Takes back what names one of [documentIds]: it was shown before they became private. */
    fun withdrawNamed(documentIds: Set<String>)
}

/** Wakes the phone's reminders up later, whether or not the app is open. */
internal interface ReminderAlarm {
    /** Replaces any earlier wake-up. [fromAlarm]: asked for by the wake-up that is running right now. */
    fun wakeIn(delay: Duration, fromAlarm: Boolean)

    fun cancel()
}

/**
 * The reminders of this phone. [refresh] reminds of what is due by now, takes back what is
 * settled and sets the next wake-up. It is cheap and idempotent: call it whenever a reminder,
 * or the document it belongs to, may have changed.
 */
class Reminders internal constructor(
    private val dao: ReminderDao,
    private val notifier: ReminderNotifier,
    private val alarm: ReminderAlarm,
    private val clock: TimeSource,
    /** Whoever locks the app does not want its documents named outside of it. */
    private val appLocked: suspend () -> Boolean,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val mutex = Mutex()

    /** Whether a reminder can reach the user; see [ReminderNotifier.canNotify]. */
    fun canNotify(): Boolean = notifier.canNotify()

    suspend fun refresh() = refresh(fromAlarm = false)

    internal suspend fun refresh(fromAlarm: Boolean) = mutex.withLock {
        val now = clock.now().atZone(zone())
        val rows = dao.documentsWithReminder().associateBy { it.id }
        val reminders = rows.values.mapNotNull { row ->
            row.reminder()?.let { StoredReminder(row.id, it, parseDayOrNull(row.reminderNotifiedOn)) }
        }.associateBy { it.documentId }
        // Settled, gone, or moved to a day that is still far away.
        val current = reminders.values.filter { it.reminder.stateOn(now.toLocalDate()) != ReminderState.LATER }
        notifier.withdrawExcept(current.mapTo(HashSet()) { it.documentId })
        notifier.withdrawNamed(rows.values.filter { it.isPrivate }.mapTo(HashSet()) { it.id })
        val plan = ReminderRules.plan(reminders.values, now, notifier.canNotify())
        val appLocked = plan.tell.isNotEmpty() && appLocked()
        for (id in plan.tell) {
            val reminder = reminders.getValue(id).reminder
            val document = rows.getValue(id).toDomain()
            notifier.show(document, discreet = appLocked || document.isPrivate)
            dao.markReminded(id, reminder.date.toString(), reminder.kind.name, reminder.daysBefore, now.toLocalDate().toString())
        }
        if (plan.tell.isNotEmpty()) ScanovaLog.info(TAG, "reminded count=${plan.tell.size}")
        val wakeAt = plan.wakeAt
        when {
            wakeAt != null -> alarm.wakeIn(Duration.between(now, wakeAt), fromAlarm)
            // The wake-up that is running was the last one; cancelling would only hit itself.
            !fromAlarm -> alarm.cancel()
        }
    }

    /** The database cannot be read any more and is erased: nothing of it may stay on screen or wake up later. */
    internal suspend fun forgetAll() = mutex.withLock {
        alarm.cancel()
        notifier.withdrawExcept(emptySet())
    }

    private companion object {
        const val TAG = "Reminders"
    }
}
