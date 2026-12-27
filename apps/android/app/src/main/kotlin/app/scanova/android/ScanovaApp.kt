package app.scanova.android

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.scanova.android.entry.EntryRequest
import app.scanova.android.update.UpdateHost
import app.scanova.android.widget.ScanWidgetProvider
import app.scanova.core.data.model.AppTool
import app.scanova.core.data.sharing.Invitation
import app.scanova.core.designsystem.component.LoadingState
import app.scanova.core.designsystem.owner.DocumentGuard
import app.scanova.feature.auth.ChangePasswordRoute
import app.scanova.feature.auth.DeleteAccountRoute
import app.scanova.feature.auth.RecoverRoute
import app.scanova.feature.auth.RecoveryCodeRoute
import app.scanova.feature.auth.SignInRoute
import app.scanova.feature.auth.SignUpRoute
import app.scanova.feature.auth.WelcomeRoute
import app.scanova.feature.documents.navigation.documentsScreens
import app.scanova.feature.documents.navigation.navigateToDocument
import app.scanova.feature.documents.navigation.navigateToInvitation
import app.scanova.feature.documents.navigation.navigateToSharePeople
import app.scanova.feature.documents.navigation.navigateToShared
import app.scanova.feature.documents.privacy.PrivateGuard
import app.scanova.feature.pairing.PairingRoute
import app.scanova.feature.scan.navigation.ScanGraph
import app.scanova.feature.scan.navigation.editorScreens
import app.scanova.feature.scan.navigation.navigateToEditor
import app.scanova.feature.scan.navigation.navigateToPhotoImport
import app.scanova.feature.scan.navigation.navigateToScan
import app.scanova.feature.scan.navigation.navigateToScanFromOutside
import app.scanova.feature.scan.navigation.scanGraph
import app.scanova.feature.scan.session.CameraMode
import app.scanova.feature.settings.navigation.navigateToSettings
import app.scanova.feature.settings.navigation.settingsScreens
import app.scanova.feature.tools.navigation.navigateToChooseFiles
import app.scanova.feature.tools.navigation.navigateToContact
import app.scanova.feature.tools.navigation.navigateToExtractText
import app.scanova.feature.tools.navigation.navigateToImport
import app.scanova.feature.tools.navigation.navigateToSave
import app.scanova.feature.tools.navigation.navigateToShare
import app.scanova.feature.tools.navigation.navigateToTool
import app.scanova.feature.tools.navigation.toolsScreens
import kotlinx.serialization.Serializable

/** Voluntary password change, reached from Settings. */
@Serializable
private data object ChangePasswordDestination

/** Sign in to back up and sync. */
@Serializable
private data object SignInDestination

/** Create a free account (open sign-up). */
@Serializable
private data object SignUpDestination

/** "Forgot your password?", with the address typed on the sign-in screen. */
@Serializable
private data class RecoverDestination(val email: String)

/** Make a recovery code for the signed-in account. */
@Serializable
private data object RecoveryCodeDestination

/** Delete the signed-in account. */
@Serializable
private data object DeleteAccountDestination

/** Use a different server than the built-in one; [pairingCode] from a scanova://pair link. */
@Serializable
private data class ServerDestination(val pairingCode: String? = null)

/**
 * The app's top level. Scanova works on the phone straight away: no server to
 * pick, no account needed. Signing in (or creating an account) is a screen like
 * any other and turns on backup and sync. See [RootViewModel].
 */
@Composable
internal fun ScanovaApp(rootViewModel: RootViewModel) {
    val state by rootViewModel.state.collectAsStateWithLifecycle()
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state.destination) {
            RootDestination.LOADING -> LoadingState()
            RootDestination.WELCOME -> WelcomeRoute(
                onGetStarted = { rootViewModel.onWelcomeDone(openSignIn = false) },
                onSignIn = { rootViewModel.onWelcomeDone(openSignIn = true) },
            )
            RootDestination.PASSWORD_CHANGE -> ChangePasswordRoute(forced = true, onDone = null)
            RootDestination.MAIN -> {
                MainNavHost(state, rootViewModel)
                // Checks the server for a newer build; shows nothing otherwise.
                UpdateHost()
            }
            RootDestination.VAULT_PROBLEM -> VaultProblemScreen(
                keysLost = state.vaultKeysLost,
                onRetry = rootViewModel::onVaultRetry,
                onReset = rootViewModel::onVaultReset,
            )
        }
    }
}

@Composable
private fun MainNavHost(state: RootUiState, rootViewModel: RootViewModel) {
    val navController = rememberNavController()
    val leaveScan: () -> Unit = { navController.popBackStack<ScanGraph>(inclusive = true) }

    // "I have an account" on the welcome screen.
    LaunchedEffect(state.openSignInOnStart) {
        if (state.openSignInOnStart) {
            rootViewModel.onSignInOnStartHandled()
            navController.navigate(SignInDestination)
        }
    }
    // A scanova://pair link: only while signed out (a server change would move the
    // account's documents to another server); otherwise it is dropped.
    LaunchedEffect(state.pendingPairingCode, state.signedIn) {
        val code = state.pendingPairingCode ?: return@LaunchedEffect
        rootViewModel.onPairingLinkConsumed()
        if (!state.signedIn) navController.navigate(ServerDestination(code))
    }

    // An invitation to a shared folder, opened from a message or the website. Signed out it
    // asks for an account first, and is still there afterwards.
    LaunchedEffect(state.pendingInvitationLink) {
        val link = state.pendingInvitationLink ?: return@LaunchedEffect
        rootViewModel.onInvitationLinkConsumed()
        // Signing in happens from the invitation: a sign-in screen below it would come back afterwards.
        if (!navController.popBackStack<SignInDestination>(inclusive = true)) {
            navController.popBackStack<SignUpDestination>(inclusive = true)
        }
        navController.navigateToInvitation(Invitation.parse(link))
    }

    // The share menu, the widget, a shortcut, the quick-settings tile or a reminder.
    LaunchedEffect(state.pendingRequest) {
        val request = state.pendingRequest ?: return@LaunchedEffect
        rootViewModel.onEntryRequestStarted()
        when (request) {
            is EntryRequest.Scan -> navController.navigateToScanFromOutside(request.mode)
            EntryRequest.ChooseFiles -> navController.navigateToChooseFiles()
            is EntryRequest.ImportFiles -> navController.navigateToImport(request.uris)
            is EntryRequest.OpenDocument -> navController.navigateToDocument(request.documentId)
        }
    }

    val startTool: (AppTool) -> Unit = { tool ->
        when (tool) {
            AppTool.ID_CARD, AppTool.SCAN_BOOK, AppTool.SCAN_WHITEBOARD, AppTool.SCAN_CARD -> navController.navigateToScanFor(tool)
            // Gallery photos are scanned like camera photos: trimmed, straightened, enhanced, reviewed.
            AppTool.IMPORT_IMAGES -> navController.navigateToPhotoImport()
            else -> navController.navigateToTool(tool)
        }
    }

    val context = LocalContext.current
    val addWidget = remember(context) {
        { ScanWidgetProvider.offer(context) }.takeIf { ScanWidgetProvider.canBeOffered(context) }
    }

    // A document read beside its list, in a wide window, was given the whole of it.
    var readingFullScreen by remember { mutableStateOf(false) }

    MainShell(
        navController = navController,
        onScan = { navController.navigateToScan() },
        navigationHidden = readingFullScreen,
    ) {
        documentsScreens(
            navController = navController,
            onScan = { navController.navigateToScan() },
            onTool = startTool,
            onEditDocument = { documentId, pageIndex -> navController.navigateToEditor(documentId, pageIndex) },
            onShareDocuments = { documentIds -> navController.navigateToShare(documentIds) },
            onExtractText = { documentId -> navController.navigateToExtractText(documentId) },
            onOpenSettings = { navController.navigateToSettings() },
            onSignIn = { navController.navigate(SignInDestination) },
            onCreateAccount = { navController.navigate(SignUpDestination) },
            onSaveDocuments = { documentIds -> navController.navigateToSave(documentIds) },
            onAddContact = { documentId -> navController.navigateToContact(documentId) },
            onFullScreenChange = { readingFullScreen = it },
        )
        scanGraph(
            navController = navController,
            onDocumentSaved = { documentId, forContact ->
                // Back where the scan started, with the new document opened on top.
                leaveScan()
                navController.navigateToDocument(documentId)
                // On top of that what a business card says, on its way to the contacts.
                if (forContact) navController.navigateToContact(documentId)
            },
            onExit = leaveScan,
        )
        editorScreens(guard = PrivateDocuments, onDone = { navController.popBackStack() })
        toolsScreens(
            navController = navController,
            guard = PrivateDocuments,
            onScan = { tool -> navController.navigateToScanFor(tool) },
            onOpenDocument = { documentId -> navController.navigateToDocument(documentId) },
            onSignDocument = { documentId -> navController.navigateToEditor(documentId, markup = true) },
            onShareWithPeople = { documentIds -> navController.navigateToSharePeople(documentIds) },
            onImportPhotos = { pictureUris -> navController.navigateToPhotoImport(pictureUris) },
        )
        settingsScreens(
            navController = navController,
            onChangePassword = { navController.navigate(ChangePasswordDestination) },
            onRecoveryCode = { navController.navigate(RecoveryCodeDestination) },
            onDeleteAccount = { navController.navigate(DeleteAccountDestination) },
            onSignIn = { navController.navigate(SignInDestination) },
            onCreateAccount = { navController.navigate(SignUpDestination) },
            onChooseServer = { navController.navigate(ServerDestination()) },
            onShowShared = { navController.navigateToShared() },
            onAddWidget = addWidget,
        )
        composable<ChangePasswordDestination> {
            ChangePasswordRoute(forced = false, onDone = { navController.popBackStack() })
        }
        composable<SignInDestination> {
            SignInRoute(
                onBack = { navController.popBackStack() },
                onCreateAccount = { navController.replace(SignUpDestination) },
                onForgotPassword = { email -> navController.navigate(RecoverDestination(email)) },
                onSignedIn = { navController.popBackStack() },
            )
        }
        composable<SignUpDestination> {
            SignUpRoute(
                onBack = { navController.popBackStack() },
                onSignIn = { navController.replace(SignInDestination) },
                onSignedUp = { navController.popBackStack() },
            )
        }
        composable<RecoverDestination> { entry ->
            RecoverRoute(
                email = entry.toRoute<RecoverDestination>().email,
                onBack = { navController.popBackStack() },
                // Signed in: back to where signing in was asked for.
                onRecovered = { navController.popBackStack<SignInDestination>(inclusive = true) },
            )
        }
        composable<RecoveryCodeDestination> {
            RecoveryCodeRoute(onDone = { navController.popBackStack() })
        }
        composable<DeleteAccountDestination> {
            DeleteAccountRoute(onDone = { navController.popBackStack() })
        }
        composable<ServerDestination> { entry ->
            PairingRoute(
                initialPairingCode = entry.toRoute<ServerDestination>().pairingCode,
                onInitialPairingCodeConsumed = {},
                onBack = { navController.popBackStack() },
                onPaired = { navController.popBackStack() },
            )
        }
    }
}

/** What stands in front of a private document on the screens outside the documents feature. */
private val PrivateDocuments: DocumentGuard = { documentIds, inDialog, onLeave, content ->
    PrivateGuard(documentIds, inDialog, onLeave, content)
}

/** Opens the camera for what [tool] scans; for pages without one. */
private fun NavController.navigateToScanFor(tool: AppTool?) = when (tool) {
    AppTool.ID_CARD -> navigateToScan(CameraMode.ID_CARD)
    AppTool.SCAN_BOOK -> navigateToScan(CameraMode.BOOK)
    AppTool.SCAN_WHITEBOARD -> navigateToScan(CameraMode.WHITEBOARD)
    AppTool.SCAN_CARD -> navigateToScan(forContact = true)
    else -> navigateToScan()
}

/** Swaps the current screen for [route] (sign-in ⇄ sign-up), so Back returns to where both started. */
private fun NavController.replace(route: Any) {
    popBackStack()
    navigate(route)
}
