package app.scanova.core.designsystem.owner

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.scanova.core.designsystem.R
import app.scanova.core.designsystem.component.QuietButton

/**
 * Asks the phone's owner to prove it is them, with a fingerprint, face or the
 * screen lock (PIN, pattern, password). The check is done entirely by Android;
 * the app only learns "yes" or "no".
 */
@Stable
class OwnerCheck internal constructor(private val activity: FragmentActivity?, private val title: String) {

    /** The phone has a screen lock (or biometrics) to ask for. Can change while the app is open. */
    val isPossible: Boolean get() = activity != null && canAuthenticate(activity)

    /** [onConfirmed] is only called for the owner; whoever backs out stays where they are. */
    fun ask(onConfirmed: () -> Unit) {
        if (activity == null) return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                // Cancelled, too many attempts, hardware unavailable: all mean "not verified".
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onConfirmed()
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        try {
            prompt.authenticate(info)
        } catch (_: IllegalArgumentException) {
            // This combination does not exist on the phone: not verified either.
        }
    }

    private companion object {
        // Strong biometrics combined with the screen lock is only supported from
        // Android 11; older versions accept the weaker biometric class with it.
        val AUTHENTICATORS: Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL
            } else {
                Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
            }

        fun canAuthenticate(context: Context): Boolean =
            BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }
}

/** @param title what the system's prompt says it is for */
@Composable
fun rememberOwnerCheck(title: String): OwnerCheck {
    val activity = LocalActivity.current as? FragmentActivity
    return remember(activity, title) { OwnerCheck(activity, title) }
}

/**
 * For what only the phone's owner may do: asks for them, and says what is missing on a phone
 * without a screen lock.
 *
 * @param title what the system's prompt says it is for
 */
@Composable
fun rememberOwnerRequest(title: String): (onConfirmed: () -> Unit) -> Unit {
    val owner = rememberOwnerCheck(title)
    var noScreenLock by rememberSaveable { mutableStateOf(false) }
    if (noScreenLock) NoScreenLockDialog(onDismiss = { noScreenLock = false })
    return remember(owner) {
        { onConfirmed -> if (owner.isPossible) owner.ask(onConfirmed) else noScreenLock = true }
    }
}

/** The phone has no screen lock, so there is nothing to ask its owner for. Leads to where one is set up. */
@Composable
private fun NoScreenLockDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.core_designsystem_no_screen_lock_title)) },
        text = { Text(stringResource(R.string.core_designsystem_no_screen_lock_body)) },
        confirmButton = {
            QuietButton(
                text = stringResource(R.string.core_designsystem_no_screen_lock_open),
                onClick = {
                    onDismiss()
                    try {
                        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                },
            )
        },
        dismissButton = {
            QuietButton(text = stringResource(R.string.core_designsystem_action_cancel), onClick = onDismiss)
        },
    )
}
