package app.scanova.android.reminders

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.bundleOf
import app.scanova.android.R
import app.scanova.android.entry.EntryIntents
import app.scanova.core.data.model.Document
import app.scanova.core.data.reminders.ReminderNotifier
import app.scanova.feature.documents.common.reminderLine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Inject

/**
 * Reminders in the phone's notification list. One per document: a later one for the same
 * document takes its place. On the lock screen it says no more than that there is one,
 * unless the user lets the phone show everything there. With the app lock on, no document
 * is named anywhere, and nothing can be changed without opening the app; the same goes for
 * a private document at any time.
 */
internal class ReminderNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ReminderNotifier {

    private val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    override fun canNotify(): Boolean {
        ensureChannel()
        // Either can be switched off in the phone's settings: the whole app, or only its reminders.
        return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    override fun show(document: Document, discreet: Boolean) {
        val reminder = document.reminder ?: return
        ensureChannel()
        val text = reminderLine(context.resources, reminder, LocalDate.now())
        manager.notify(document.id, NOTIFICATION_ID, notification(document, text, discreet))
    }

    override fun withdrawExcept(documentIds: Set<String>) {
        manager.activeNotifications
            .filter { it.id == NOTIFICATION_ID && it.tag !in documentIds }
            .forEach { manager.cancel(it.tag, NOTIFICATION_ID) }
    }

    override fun withdrawNamed(documentIds: Set<String>) {
        manager.activeNotifications
            .filter { it.id == NOTIFICATION_ID && it.tag in documentIds && !it.notification.extras.getBoolean(DISCREET) }
            .forEach { manager.cancel(it.tag, NOTIFICATION_ID) }
    }

    private fun notification(document: Document, text: String, discreet: Boolean): Notification {
        val unnamed = context.getString(R.string.reminder_hidden)
        // The document is part of each intent's address, so two documents never share one.
        val open = PendingIntent.getActivities(context, 0, EntryIntents.openDocument(context, document.id), PENDING_FLAGS)
        val notification = base()
            .setContentTitle(if (discreet) unnamed else document.title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base().setContentTitle(unnamed).build())
            .addExtras(bundleOf(DISCREET to discreet))
        if (!discreet) notification.addAction(doneAction(document))
        return notification.build()
    }

    private fun doneAction(document: Document): NotificationCompat.Action {
        val done = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderDoneReceiver::class.java).setData(EntryIntents.documentAddress(document.id)),
            PENDING_FLAGS,
        )
        return NotificationCompat.Action.Builder(null, context.getString(R.string.reminder_done), done)
            // Not from a locked phone, by whoever happens to hold it.
            .setAuthenticationRequired(true)
            .build()
    }

    private fun base(): NotificationCompat.Builder = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_tile_scan)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)

    /** Creating it again changes nothing the user has set for it. */
    private fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = context.getString(R.string.reminder_channel_description)
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL = "reminders"
        const val NOTIFICATION_ID = 1

        /** Whether the notification keeps to itself which document it is about. */
        const val DISCREET = "app.scanova.discreet"
        const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface ReminderNotificationsModule {
    @Binds
    fun reminderNotifier(notifications: ReminderNotifications): ReminderNotifier
}
