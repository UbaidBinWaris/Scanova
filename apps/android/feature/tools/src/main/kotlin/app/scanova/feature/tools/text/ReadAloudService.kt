package app.scanova.feature.tools.text

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.scanova.core.common.log.ScanovaLog
import app.scanova.feature.tools.R
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The reading that goes on when the app is not on screen: at most one, the last that was started. */
@Singleton
internal class ReadAloudSession @Inject constructor(@ApplicationContext private val context: Context) {
    var reader: ReadAloud? = null
        private set

    /** The service is there, and follows [reader] by itself. */
    var isKept: Boolean = false

    /** Keeps [reader] going with the screen off or another app open, until it stops. */
    fun begin(reader: ReadAloud) {
        if (isKept && this.reader === reader) return
        this.reader = reader
        try {
            ContextCompat.startForegroundService(context, Intent(context, ReadAloudService::class.java))
        } catch (e: IllegalStateException) {
            // Not on screen any more. Reading works all the same, for as long as Android lets the app run.
            ScanovaLog.warn(TAG, "service_not_started", e)
        }
    }

    /** Lets go of a reader that has stopped, and with it of the document's text. */
    fun end(reader: ReadAloud) {
        if (this.reader === reader) this.reader = null
    }

    private companion object {
        const val TAG = "ReadAloudSession"
    }
}

/** What the phone's media controls can do with a reading. */
internal fun ReadAloudState.actions(): Long {
    var actions = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
    actions = actions or if (isTalking) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
    if (index > 0) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
    if (index < parts.lastIndex) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
    return actions
}

/**
 * [isLocked]: the document is in the private folder, and that has locked again, as it does when the
 * screen goes off. The voice may finish what its owner started, but the phone's media controls,
 * which anyone can press, do not start it again.
 */
internal fun ReadAloudState.isOverWhenPaused(isLocked: Boolean): Boolean = isLocked && isOpen && !isTalking

/**
 * Keeps the voice going while the screen is off or another app is open, with the phone's own media
 * controls to pause, skip and stop. They show on the lock screen, in a car and on a watch, so they
 * never say which document is being read.
 */
@AndroidEntryPoint
internal class ReadAloudService : Service() {

    @Inject
    lateinit var session: ReadAloudSession

    private val scope: CoroutineScope = MainScope()
    private var watching: Job? = null
    private var lastStart = 0
    private lateinit var media: MediaSession
    private lateinit var wakeLock: PowerManager.WakeLock

    // Headphones pulled out: a document is not read to everyone around.
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            session.reader?.pause()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session.isKept = true
        val channel = NotificationChannel(CHANNEL, getString(R.string.feature_tools_read_aloud), NotificationManager.IMPORTANCE_LOW)
        channel.description = getString(R.string.feature_tools_read_channel_description)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "scanova:read-aloud")
        wakeLock.setReferenceCounted(false)
        media = MediaSession(this, TAG)
        media.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.feature_tools_read_notification))
                // The lock screen reads out "… by …": without it, a screen reader says "by null".
                .putString(MediaMetadata.METADATA_KEY_ARTIST, applicationInfo.loadLabel(packageManager).toString())
                .build(),
        )
        media.setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() {
                    session.reader?.resume()
                }

                override fun onPause() {
                    session.reader?.pause()
                }

                override fun onSkipToPrevious() = perform(ACTION_PREVIOUS)

                override fun onSkipToNext() = perform(ACTION_NEXT)

                override fun onStop() = perform(ACTION_STOP)

                override fun onCustomAction(action: String, extras: Bundle?) = perform(action)
            },
        )
        media.isActive = true
        ContextCompat.registerReceiver(this, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val reader = session.reader
        // Android wants this first, even when there is nothing left to read.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(reader?.state?.value ?: ReadAloudState()),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        val action = intent?.action
        when {
            reader == null -> finish()
            action != null -> perform(action)
            else -> {
                watching?.cancel()
                watching = scope.launch { reader.state.collectLatest { state -> follow(reader, state) } }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun follow(reader: ReadAloud, state: ReadAloudState) {
        if (!state.isOpen) {
            session.end(reader)
            finish()
            return
        }
        media.setPlaybackState(playbackState(state))
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(state))
        if (state.isTalking) {
            // Renewed with every sentence, so it never outlives a voice that got stuck.
            wakeLock.acquire(SENTENCE_LIMIT_MILLIS)
        } else {
            wakeLock.release()
            // Forgotten: the controls go. In the app, reading still goes on from here.
            delay(PAUSE_LIMIT_MILLIS)
            finish()
        }
    }

    private fun perform(action: String) {
        val reader = session.reader ?: return
        when (action) {
            ACTION_PLAY_PAUSE -> if (reader.state.value.isTalking) reader.pause() else reader.resume()
            ACTION_PREVIOUS -> reader.skip(-1)
            ACTION_NEXT -> reader.skip(1)
            ACTION_STOP -> reader.stop()
        }
    }

    /** Scanova was swiped away from the recent apps. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        session.reader?.stop()
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Not if reading has just been started again.
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        session.isKept = false
        scope.cancel()
        unregisterReceiver(unplugged)
        wakeLock.release()
        media.release()
        super.onDestroy()
    }

    private fun playbackState(state: ReadAloudState): PlaybackState = PlaybackState.Builder()
        .setActions(state.actions())
        .setState(
            if (state.isTalking) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
            PlaybackState.PLAYBACK_POSITION_UNKNOWN,
            if (state.isTalking) state.speed else 0f,
        )
        // Android 13 and later take their buttons from here, not from the notification.
        .addCustomAction(ACTION_STOP, getString(R.string.feature_tools_read_stop), R.drawable.feature_tools_ic_stop)
        .build()

    private fun notification(state: ReadAloudState): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)
            ?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.feature_tools_ic_reading)
            .setContentTitle(getString(R.string.feature_tools_read_notification))
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(state.isTalking)
            .setShowWhen(false)
            .addAction(button(ACTION_PREVIOUS, R.drawable.feature_tools_ic_previous, R.string.feature_tools_read_previous))
            .addAction(
                if (state.isTalking) {
                    button(ACTION_PLAY_PAUSE, R.drawable.feature_tools_ic_pause, R.string.feature_tools_read_pause)
                } else {
                    button(ACTION_PLAY_PAUSE, R.drawable.feature_tools_ic_play, R.string.feature_tools_read_play)
                },
            )
            .addAction(button(ACTION_NEXT, R.drawable.feature_tools_ic_next, R.string.feature_tools_read_next))
            .addAction(button(ACTION_STOP, R.drawable.feature_tools_ic_stop, R.string.feature_tools_read_stop))
            .setStyle(Notification.MediaStyle().setMediaSession(media.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun button(action: String, icon: Int, label: Int): Notification.Action {
        val intent = Intent(this, ReadAloudService::class.java).setAction(action)
        val pending = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), pending).build()
    }

    private companion object {
        const val TAG = "ReadAloudService"
        const val CHANNEL = "read_aloud"

        /** Reminders use 1, with a document as the tag. */
        const val NOTIFICATION_ID = 2
        const val ACTION_PLAY_PAUSE = "app.scanova.read.PLAY_PAUSE"
        const val ACTION_PREVIOUS = "app.scanova.read.PREVIOUS"
        const val ACTION_NEXT = "app.scanova.read.NEXT"
        const val ACTION_STOP = "app.scanova.read.STOP"

        /** The longest a single part can take, read slowly. */
        const val SENTENCE_LIMIT_MILLIS = 5 * 60_000L
        const val PAUSE_LIMIT_MILLIS = 10 * 60_000L
    }
}
