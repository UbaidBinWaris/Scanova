package app.scanova.feature.documents.sharing

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.Document
import app.scanova.core.data.model.PairedServer
import app.scanova.core.data.model.PairingCode
import app.scanova.core.data.model.SyncState
import app.scanova.core.data.pairing.PairingRepository
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.FolderContents
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.FolderPeople
import app.scanova.core.data.sharing.Invitation
import app.scanova.core.data.sharing.InvitationPreview
import app.scanova.core.data.sharing.LinkedDocument
import app.scanova.core.data.sharing.NewInvitation
import app.scanova.core.data.sharing.ShareLink
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.core.data.sharing.SharingRepository
import app.scanova.core.data.sharing.SharingState
import app.scanova.core.data.sync.SyncScheduler
import java.lang.reflect.Proxy
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow

/** The server's side of sharing. [asked] is what it was asked for, [failure] its answer to everything once set. */
internal class FakeSharing(access: SharingState = SharingState.READY) : SharingRepository {
    override val state = MutableStateFlow(access)
    val asked = mutableListOf<String>()
    var failure: AppError? = null
    var folders = listOf(folder())
    var links = listOf(link())
    var contents = FolderContents(folder(), listOf(folderDocument()), FolderPeople("Sara", emptyList(), emptyList()))
    var preview = InvitationPreview("Our flat", "Sara", FolderAccess.CONTRIBUTOR, alreadyIn = false, expiresAt = null)

    private fun <T> answer(request: String, value: () -> T): AppResult<T> {
        asked += request
        return failure?.let { AppResult.Failure(it) } ?: AppResult.Success(value())
    }

    override suspend fun links() = answer("links") { links }

    override suspend fun createLink(documentIds: List<String>, days: Int, password: String?) =
        answer("create link $documentIds $days ${password != null}") { link() }

    override suspend fun endLink(id: String) = answer("end $id") {}

    override suspend fun folders() = answer("folders") { folders }

    override suspend fun folder(id: String) = answer("folder $id") { contents }

    override suspend fun createFolder(name: String) = answer("create $name") { folder(id = "new", name = name) }

    override suspend fun renameFolder(id: String, name: String) = answer("rename $id $name") {}

    override suspend fun deleteFolder(id: String) = answer("delete $id") {}

    override suspend fun leaveFolder(id: String) = answer("leave $id") {}

    override suspend fun addDocuments(folderId: String, documentIds: List<String>) = answer("add $documentIds to $folderId") {}

    override suspend fun removeDocument(folderId: String, documentId: String) = answer("take out $documentId") {}

    override suspend fun invite(folderId: String, access: FolderAccess) =
        answer("invite $access") { NewInvitation(access, "https://example.org/app/join/1#secret", null) }

    override suspend fun withdrawInvitation(folderId: String, invitationId: String) = answer("withdraw $invitationId") {}

    override suspend fun removeMember(folderId: String, memberId: String) = answer("remove $memberId") {}

    override suspend fun look(invitation: Invitation) = answer("look ${invitation.id}") { preview }

    override suspend fun accept(invitation: Invitation) = answer("accept ${invitation.id}") { folder() }

    override suspend fun pdf(folderId: String, documentId: String) = answer("pdf $documentId") { ByteArray(0) }

    override suspend fun preview(folderId: String, documentId: String) = answer("preview $documentId") { ByteArray(0) }

    override suspend fun saveCopy(folderId: String, document: FolderDocument) = answer("copy ${document.id}") { "copy" }
}

/** A server that says, when asked, whether it has [sharing]; [onAsked] is what the answer changes. */
internal class FakePairing(private val sharing: Boolean, private val onAsked: () -> Unit = {}) : PairingRepository {
    var asked = 0
    override val pairedServer = emptyFlow<PairedServer?>()

    override fun parsePairingCode(text: String): PairingCode? = null

    override fun isValidFingerprint(fingerprint: String): Boolean = false

    override fun isValidServerUrl(serverUrl: String): Boolean = false

    override suspend fun pair(serverUrl: String, caFingerprint: String?): AppResult<PairedServer> = error("not asked for")

    override suspend fun refreshServerInfo(): AppResult<PairedServer> {
        asked++
        onAsked()
        return AppResult.Success(SERVER.copy(sharing = sharing))
    }

    override suspend fun unpair() = Unit

    private companion object {
        val SERVER = PairedServer(
            url = "https://api.example.org",
            caFingerprint = null,
            name = null,
            serverVersion = null,
            serverOcr = false,
            ai = false,
        )
    }
}

/** A library that only shows its [documents]: enough for what the sharing screens ask of it. */
internal fun libraryOf(documents: Flow<List<Document>>): DocumentRepository = Proxy.newProxyInstance(
    DocumentRepository::class.java.classLoader,
    arrayOf(DocumentRepository::class.java),
) { _, method, _ -> if (method.name == "observeDocuments") documents else error("not asked for: ${method.name}") } as DocumentRepository

internal class FakeBackup : SyncScheduler {
    var asked = 0

    override fun requestSync() {
        asked++
    }

    override fun startPeriodicSync() = Unit

    override fun cancelAll() = Unit
}

internal object TestDispatchers : AppDispatchers {
    override val main: CoroutineDispatcher = Dispatchers.Unconfined
    override val io: CoroutineDispatcher = Dispatchers.Unconfined
    override val default: CoroutineDispatcher = Dispatchers.Unconfined
}

internal val NOT_FOUND = AppError.Api(ApiErrorCode.NOT_FOUND, 404)

internal fun folder(id: String = "f1", name: String = "Our flat", access: FolderAccess = FolderAccess.OWNER) =
    SharedFolder(id, name, access, ownerName = "Sara", peopleCount = 2, documentCount = 1)

internal fun folderDocument(id: String = "d1", isYours: Boolean = false) = FolderDocument(
    id = id,
    title = "Lease",
    pageCount = 3,
    sizeBytes = 1_000,
    hasPreview = true,
    sharedBy = "Omar",
    isYours = isYours,
    capturedAt = null,
    contentSha256 = "00",
)

internal fun link(id: String = "l1", documentId: String = "d1") = ShareLink(
    id = id,
    address = "https://example.org/s/1#secret",
    documents = listOf(LinkedDocument(documentId, "Lease")),
    hasPassword = false,
    stopped = false,
    openCount = 0,
    expiresAt = null,
)

internal fun document(id: String, sync: SyncState = SyncState.SYNCED, changed: Boolean = false) = Document(
    id = id,
    title = "Document $id",
    tags = emptyList(),
    pageCount = 1,
    sizeBytes = 1_000,
    capturedAt = Instant.EPOCH,
    updatedAt = Instant.EPOCH,
    syncState = sync,
    hasUnsyncedChanges = changed,
    syncError = null,
    storedOnDevice = true,
)
