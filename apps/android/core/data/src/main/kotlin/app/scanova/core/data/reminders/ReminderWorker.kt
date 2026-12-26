package app.scanova.core.data.reminders

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.security.keys.VaultUnavailableException
import app.scanova.core.security.keys.VaultUnrecoverableException
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * [ReminderAlarm] as one waiting WorkManager job. It survives a restart of the phone and needs
 * no permission for exact alarms; on a phone lying idle it may run a little late, which a
 * reminder for the day can afford.
 */
internal class WorkManagerReminderAlarm(private val context: Context) : ReminderAlarm {

    override fun wakeIn(delay: Duration, fromAlarm: Boolean) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay.toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        // The running job cannot replace itself, that would cancel it: its successor queues behind it.
        val policy = if (fromAlarm) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, policy, request)
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
    }

    private companion object {
        const val UNIQUE_NAME = "scanova-reminders"
        const val BACKOFF_SECONDS = 60L
    }
}

/** The wake-up set by [WorkManagerReminderAlarm]. */
@HiltWorker
internal class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val reminders: Reminders,
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = try {
        reminders.refresh(fromAlarm = true)
        Result.success()
    } catch (e: VaultUnrecoverableException) {
        // The keys are gone; the app resets itself on next launch.
        ScanovaLog.error(TAG, "reminders_aborted_keys_unavailable", e)
        Result.failure()
    } catch (e: VaultUnavailableException) {
        // Usually passes, for example right after the phone started.
        retry("reminders_keys_busy", e)
    } catch (e: IOException) {
        retry("reminders_io_failure", e)
    }

    /** Opening the app, or any sync, sets the next wake-up again should this one give up. */
    private fun retry(event: String, cause: Exception): Result {
        ScanovaLog.warn(TAG, event, cause)
        return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
    }

    private companion object {
        const val TAG = "ReminderWorker"
        const val MAX_ATTEMPTS = 5
    }
}
