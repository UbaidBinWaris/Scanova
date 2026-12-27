package app.scanova.feature.documents.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.scanova.core.data.sharing.Invitation
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.feature.documents.sharing.AddDocumentsRoute
import app.scanova.feature.documents.sharing.JoinRoute
import app.scanova.feature.documents.sharing.SharePeopleRoute
import app.scanova.feature.documents.sharing.SharedDocumentRoute
import app.scanova.feature.documents.sharing.SharedFolderRoute
import app.scanova.feature.documents.sharing.SharedRoute
import kotlinx.serialization.Serializable

/** The shared folders someone is in, and the links they have sent. */
@Serializable
internal data object SharedDestination

/** One shared folder. [name] is shown until the folder has been fetched. */
@Serializable
internal data class SharedFolderDestination(val folderId: String, val name: String)

/** Choosing own documents to put in a shared folder. */
@Serializable
internal data class AddDocumentsDestination(val folderId: String, val folderName: String)

/** Reading a document in a shared folder. */
@Serializable
internal data class SharedDocumentDestination(val folderId: String, val documentId: String, val title: String)

/** Sharing own documents with other people: with a link, or in a shared folder. */
@Serializable
internal data class SharePeopleDestination(val documentIds: List<String>)

/** An invitation to a shared folder; empty when its address was not complete. */
@Serializable
internal data class JoinDestination(val invitationId: String = "", val secret: String = "") {
    val invitation: Invitation? get() = if (secret.isEmpty()) null else Invitation(invitationId, secret)

    /** Without the secret, so that it cannot end up in a log. */
    override fun toString(): String = "JoinDestination($invitationId)"
}

fun NavController.navigateToShared() = navigate(SharedDestination) { launchSingleTop = true }

fun NavController.navigateToSharePeople(documentIds: List<String>) = navigate(SharePeopleDestination(documentIds))

/**
 * Opens an [invitation]; null for one whose address was not complete, which is then explained.
 * It takes the place of an invitation that is still open.
 */
fun NavController.navigateToInvitation(invitation: Invitation?) =
    navigate(invitation?.let { JoinDestination(it.id, it.secret) } ?: JoinDestination()) {
        popUpTo<JoinDestination> { inclusive = true }
    }

private fun SharedFolder.destination() = SharedFolderDestination(id, name)

/**
 * Links and shared folders (docs/ARCHITECTURE.md §5.6).
 *
 * @param onSignIn, onCreateAccount sharing needs an account; both return here.
 */
fun NavGraphBuilder.sharingScreens(navController: NavController, onSignIn: () -> Unit, onCreateAccount: () -> Unit) {
    composable<SharedDestination> { entry ->
        SharedRoute(
            onBack = { navController.popIfCurrent(entry) },
            onOpenFolder = { navController.navigate(it.destination()) },
            onInvitation = navController::navigateToInvitation,
            onSignIn = onSignIn,
            onCreateAccount = onCreateAccount,
        )
    }
    composable<SharedFolderDestination> { entry ->
        val destination = entry.toRoute<SharedFolderDestination>()
        SharedFolderRoute(
            destination = destination,
            onBack = { navController.popIfCurrent(entry) },
            onOpenDocument = { navController.navigate(SharedDocumentDestination(destination.folderId, it.id, it.title)) },
            onOpenOwnDocument = navController::navigateToDocument,
            onAddDocuments = { navController.navigate(AddDocumentsDestination(destination.folderId, destination.name)) },
        )
    }
    composable<AddDocumentsDestination> { entry ->
        AddDocumentsRoute(destination = entry.toRoute(), onDone = { navController.popIfCurrent(entry) })
    }
    composable<SharedDocumentDestination> { entry ->
        SharedDocumentRoute(
            destination = entry.toRoute(),
            onBack = { navController.popIfCurrent(entry) },
            onOpenOwnDocument = navController::navigateToDocument,
        )
    }
    composable<SharePeopleDestination> { entry ->
        SharePeopleRoute(
            destination = entry.toRoute(),
            onBack = { navController.popIfCurrent(entry) },
            onShared = { navController.replace<SharePeopleDestination>(it.destination()) },
            onSignIn = onSignIn,
            onCreateAccount = onCreateAccount,
        )
    }
    composable<JoinDestination> { entry ->
        JoinRoute(
            destination = entry.toRoute(),
            onBack = { navController.popIfCurrent(entry) },
            onJoined = { navController.replace<JoinDestination>(it.destination()) },
            onShowFolders = { navController.replace<JoinDestination>(SharedDestination) },
            onSignIn = onSignIn,
            onCreateAccount = onCreateAccount,
        )
    }
}

/** Goes on to [next] in place of the [Current] screen, so Back does not return to something that is done. */
private inline fun <reified Current : Any> NavController.replace(next: Any) = navigate(next) {
    popUpTo<Current> { inclusive = true }
    launchSingleTop = true
}

/** Closes [entry] only while it is on top, so a late or repeated callback never closes the screen below it. */
private fun NavController.popIfCurrent(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}
