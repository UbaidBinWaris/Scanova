package app.scanova.android.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.scanova.android.entry.EntryIntents
import app.scanova.core.common.coroutines.ApplicationScope
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** "Done" on a reminder's notification: settles it without opening the app. */
@AndroidEntryPoint
class ReminderDoneReceiver : BroadcastReceiver() {

    @Inject lateinit var documents: DocumentRepository

    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val documentId = EntryIntents.documentId(intent.data) ?: return
        val pending = goAsync()
        scope.launch {
            try {
                // Taking the reminder away takes its notification with it. If it fails, both stay.
                val result = documents.setReminder(documentId, null)
                if (result is AppResult.Failure) ScanovaLog.warn(TAG, "reminder_done_failed")
            } catch (e: Exception) {
                ScanovaLog.warn(TAG, "reminder_done_failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "Reminders"
    }
}
