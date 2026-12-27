package app.scanova.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import app.scanova.feature.settings.SettingsRoute
import app.scanova.feature.settings.me.MeRoute
import app.scanova.feature.settings.sessions.SessionsRoute
import kotlinx.serialization.Serializable

/** The Me tab: account, backup, storage, appearance, and the way into Settings. */
@Serializable
data object MeDestination

@Serializable
data object SettingsDestination

@Serializable
internal data object SessionsDestination

fun NavController.navigateToSettings() = navigate(SettingsDestination)

/**
 * @param onChangePassword, onRecoveryCode, onDeleteAccount, onSignIn, onCreateAccount, onChooseServer
 * open screens that belong to other features.
 * @param onAddWidget offers the home-screen widget; null when the phone's home screen cannot.
 */
fun NavGraphBuilder.settingsScreens(
    navController: NavController,
    onChangePassword: () -> Unit,
    onRecoveryCode: () -> Unit,
    onDeleteAccount: () -> Unit,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onChooseServer: () -> Unit,
    onShowShared: () -> Unit,
    onAddWidget: (() -> Unit)?,
) {
    composable<MeDestination> {
        MeRoute(
            onOpenSettings = navController::navigateToSettings,
            onSignIn = onSignIn,
            onCreateAccount = onCreateAccount,
            onCreateRecoveryCode = onRecoveryCode,
            onShowShared = onShowShared,
            onAddWidget = onAddWidget,
        )
    }
    composable<SettingsDestination> {
        SettingsRoute(
            onBack = { navController.popBackStack() },
            onChangePassword = onChangePassword,
            onRecoveryCode = onRecoveryCode,
            onDeleteAccount = onDeleteAccount,
            onShowSessions = { navController.navigate(SessionsDestination) },
            onChooseServer = onChooseServer,
        )
    }
    composable<SessionsDestination> {
        SessionsRoute(onBack = { navController.popBackStack() })
    }
}
