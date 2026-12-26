package app.scanova.feature.documents.common

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.scanova.core.common.log.ScanovaLog

/** Asks for what a reminder needs to reach the user. */
internal class NotificationAccess(
    /** Asks once, when the first reminder is set. Does nothing when Android has no question to ask. */
    val ask: () -> Unit,
    /** Asks, or opens the phone's settings when Android no longer lets the app ask. */
    val turnOn: () -> Unit,
)

/** @param onAnswered the user answered; whether notifications are allowed now has to be looked up. */
@Composable
internal fun rememberNotificationAccess(onAnswered: () -> Unit): NotificationAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val answered by rememberUpdatedState(onAnswered)
    var settingsWanted by remember { mutableStateOf(false) }
    var explained by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Refused without a question on screen: Android has stopped asking, only its settings help now.
        val silent = !granted && !explained && activity?.let(::canExplain) != true
        if (settingsWanted && silent) openNotificationSettings(context)
        settingsWanted = false
        answered()
    }
    return remember(context, activity, launcher) {
        val request = { orSettings: Boolean ->
            if (needsPermission(context)) {
                settingsWanted = orSettings
                explained = activity?.let(::canExplain) == true
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (orSettings) {
                // Allowed once and switched off since, or an Android without the question.
                openNotificationSettings(context)
            }
        }
        NotificationAccess(ask = { request(false) }, turnOn = { request(true) })
    }
}

private fun needsPermission(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

private fun canExplain(activity: Activity): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        ScanovaLog.warn("Viewer", "notification_settings_missing", e)
    }
}
