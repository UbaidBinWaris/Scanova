package app.scanova.core.data.sharing

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.AppResult
import app.scanova.core.common.result.flatMap
import app.scanova.core.common.result.map
import app.scanova.core.common.util.sha256
import app.scanova.core.common.util.toHex
import app.scanova.core.data.auth.AuthRepository
import app.scanova.core.data.documents.DocumentRepository
import app.scanova.core.data.model.AuthState
import app.scanova.core.data.pairing.PairingRepository
import app.scanova.core.data.util.parseInstantOrNull
import app.scanova.core.network.ScanovaRemote
import app.scanova.core.network.api.CreateDocumentRequest
import app.scanova.core.network.api.CreateLinkRequest
import app.scanova.core.network.api.CreatedInvitationDto
import app.scanova.core.network.api.FolderDocumentDto
import app.scanova.core.network.api.InvitationPreviewDto
import app.scanova.core.network.api.ShareLinkDto
import app.scanova.core.network.api.SharedFolderDto
import app.scanova.core.network.api.SharedFolderPeopleDto
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/**
 * Links and shared folders (docs/ARCHITECTURE.md §5.6). They live on the server:
 * every call goes there, and nothing of what other people share is written to
 * this phone.
 */
interface SharingRepository {
    val state: Flow<SharingState>

    /** The own links that still work or were stopped, newest first. */
    suspend fun links(): AppResult<List<ShareLink>>

    /** Makes a link to own documents, which have to be on the server. */
    suspend fun createLink(documentIds: List<String>, days: Int, password: String?): AppResult<ShareLink>

    /** The link stops working at once. */
    suspend fun endLink(id: String): AppResult<Unit>

    /** Folders the signed-in person made or is in. */
    suspend fun folders(): AppResult<List<SharedFolder>>

    suspend fun folder(id: String): AppResult<FolderContents>

    suspend fun createFolder(name: String): AppResult<SharedFolder>

    suspend fun renameFolder(id: String, name: String): AppResult<Unit>

    /** Ends the folder for everyone. Every document stays with its owner. */
    suspend fun deleteFolder(id: String): AppResult<Unit>

    suspend fun leaveFolder(id: String): AppResult<Unit>

    /** Puts own documents in a folder; those already there stay as they are. */
    suspend fun addDocuments(folderId: String, documentIds: List<String>): AppResult<Unit>

    suspend fun removeDocument(folderId: String, documentId: String): AppResult<Unit>

    suspend fun invite(folderId: String, access: FolderAccess): AppResult<NewInvitation>

    suspend fun withdrawInvitation(folderId: String, invitationId: String): AppResult<Unit>

    suspend fun removeMember(folderId: String, memberId: String): AppResult<Unit>

    /** What an invitation is for. Does not use it up. */
    suspend fun look(invitation: Invitation): AppResult<InvitationPreview>

    /** Joins the folder; uses the invitation up. */
    suspend fun accept(invitation: Invitation): AppResult<SharedFolder>

    /** The PDF of a document in a shared folder. Kept in memory only. */
    suspend fun pdf(folderId: String, documentId: String): AppResult<ByteArray>

    /** A small JPEG of its first page. */
    suspend fun preview(folderId: String, documentId: String): AppResult<ByteArray>

    /** Puts a copy of someone else's document in the own library and returns its id. */
    suspend fun saveCopy(folderId: String, document: FolderDocument): AppResult<String>

    companion object {
        /** The most documents one link holds. */
        const val MAX_LINK_DOCUMENTS = 50
        const val MIN_LINK_PASSWORD_LENGTH = 6
        const val MAX_LINK_PASSWORD_LENGTH = 128
        const val MAX_FOLDER_NAME_LENGTH = 80
    }
}

internal class SharingRepositoryImpl(
    private val remote: ScanovaRemote,
    private val documents: DocumentRepository,
    auth: AuthRepository,
    pairing: PairingRepository,
    private val dispatchers: AppDispatchers,
    /** Outlives the screens: a copy that was asked for is finished, whatever is looked at next. */
    private val scope: CoroutineScope,
) : SharingRepository {

    override val state: Flow<SharingState> = combine(pairing.pairedServer, auth.authState) { server, account ->
        when {
            server?.sharing != true -> SharingState.UNSUPPORTED
            account is AuthState.SignedIn -> SharingState.READY
            else -> SharingState.SIGNED_OUT
        }
    }.distinctUntilChanged()

    override suspend fun links(): AppResult<List<ShareLink>> = remote.links().map { links -> links.map { it.toDomain() } }

    override suspend fun createLink(documentIds: List<String>, days: Int, password: String?): AppResult<ShareLink> =
        remote.createLink(CreateLinkRequest(documentIds, days, password)).map { it.toDomain() }

    override suspend fun endLink(id: String): AppResult<Unit> = remote.endLink(id).map { }

    override suspend fun folders(): AppResult<List<SharedFolder>> =
        remote.sharedFolders().map { folders -> folders.map { it.toDomain() } }

    override suspend fun folder(id: String): AppResult<FolderContents> = coroutineScope {
        val documents = async { remote.folderDocuments(id) }
        val people = async { remote.sharedFolderPeople(id) }
        remote.sharedFolder(id).flatMap { folder ->
            documents.await().flatMap { inFolder ->
                people.await().map { FolderContents(folder.toDomain(), inFolder.map { it.toDomain() }, it.toDomain()) }
            }
        }
    }

    override suspend fun createFolder(name: String): AppResult<SharedFolder> =
        remote.createSharedFolder(name.trim()).map { it.toDomain() }

    override suspend fun renameFolder(id: String, name: String): AppResult<Unit> =
        remote.renameSharedFolder(id, name.trim()).map { }

    override suspend fun deleteFolder(id: String): AppResult<Unit> = remote.deleteSharedFolder(id).map { }

    override suspend fun leaveFolder(id: String): AppResult<Unit> = remote.leaveSharedFolder(id).map { }

    override suspend fun addDocuments(folderId: String, documentIds: List<String>): AppResult<Unit> {
        for (part in documentIds.chunked(DOCUMENTS_PER_ADDITION)) {
            val added = remote.addFolderDocuments(folderId, part)
            if (added is AppResult.Failure) return added
        }
        return AppResult.Success(Unit)
    }

    override suspend fun removeDocument(folderId: String, documentId: String): AppResult<Unit> =
        remote.removeFolderDocument(folderId, documentId).map { }

    override suspend fun invite(folderId: String, access: FolderAccess): AppResult<NewInvitation> =
        remote.inviteToFolder(folderId, access.name).map { it.toDomain() }

    override suspend fun withdrawInvitation(folderId: String, invitationId: String): AppResult<Unit> =
        remote.withdrawInvitation(folderId, invitationId).map { }

    override suspend fun removeMember(folderId: String, memberId: String): AppResult<Unit> =
        remote.removeFolderMember(folderId, memberId).map { }

    override suspend fun look(invitation: Invitation): AppResult<InvitationPreview> =
        remote.lookAtInvitation(invitation.id, invitation.secret).map { it.toDomain() }

    override suspend fun accept(invitation: Invitation): AppResult<SharedFolder> =
        remote.acceptInvitation(invitation.id, invitation.secret).map { it.toDomain() }

    override suspend fun pdf(folderId: String, documentId: String): AppResult<ByteArray> = withContext(dispatchers.io) {
        remote.downloadFolderDocument(folderId, documentId) { it.readBytes() }
    }

    override suspend fun preview(folderId: String, documentId: String): AppResult<ByteArray> =
        remote.folderDocumentPreview(folderId, documentId)

    /**
     * An ordinary new document with the same file: it counts towards the own
     * storage and stays when the folder is gone. It goes straight from one place
     * on the server to the other through this phone's memory, and then comes to
     * the library the way every document from another device does.
     */
    override suspend fun saveCopy(folderId: String, document: FolderDocument): AppResult<String> =
        scope.async { copy(folderId, document) }.await()

    private suspend fun copy(folderId: String, document: FolderDocument): AppResult<String> {
        val pdf = when (val read = pdf(folderId, document.id)) {
            is AppResult.Success -> read.value
            is AppResult.Failure -> return read
        }
        val id = UUID.randomUUID().toString()
        val request = CreateDocumentRequest(
            id = id,
            title = document.title,
            pageCount = document.pageCount,
            capturedAt = (document.capturedAt ?: Instant.now()).toString(),
        )
        val sent = remote.createDocument(request).flatMap {
            remote.uploadFile(id, sha256(pdf).toHex(), pdf.size.toLong()) { pdf.inputStream() }
        }
        if (sent is AppResult.Failure) {
            // Without its file it would stay behind as an empty document (no room left, for example).
            remote.deleteDocument(id)
            return sent
        }
        // The copy is safe on the server; should this fail, the next backup brings it here.
        documents.refresh()
        return AppResult.Success(id)
    }

    private fun ShareLinkDto.toDomain() = ShareLink(
        id = id,
        address = url,
        documents = documents.map { LinkedDocument(it.id, it.title) },
        hasPassword = hasPassword,
        stopped = stopped,
        openCount = openCount,
        expiresAt = parseInstantOrNull(expiresAt),
    )

    private fun SharedFolderDto.toDomain() = SharedFolder(
        id = id,
        name = name,
        access = FolderAccess.of(access),
        ownerName = ownerName,
        peopleCount = peopleCount,
        documentCount = documentCount,
    )

    private fun SharedFolderPeopleDto.toDomain() = FolderPeople(
        ownerName = ownerName,
        members = members.map { FolderMember(it.id, it.name, it.email, FolderAccess.of(it.role), it.isYou) },
        invitations = invitations.map { OpenInvitation(it.id, FolderAccess.of(it.role), parseInstantOrNull(it.expiresAt)) },
    )

    private fun FolderDocumentDto.toDomain() = FolderDocument(
        id = id,
        title = title,
        pageCount = pageCount,
        sizeBytes = sizeBytes,
        hasPreview = hasPreview,
        sharedBy = sharedBy,
        isYours = isYours,
        capturedAt = parseInstantOrNull(capturedAt),
        contentSha256 = contentSha256,
    )

    private fun CreatedInvitationDto.toDomain() = NewInvitation(FolderAccess.of(role), url, parseInstantOrNull(expiresAt))

    private fun InvitationPreviewDto.toDomain() =
        InvitationPreview(folderName, ownerName, FolderAccess.of(role), alreadyIn, parseInstantOrNull(expiresAt))

    private companion object {
        /** The most the server puts in a folder at once. */
        const val DOCUMENTS_PER_ADDITION = 100
    }
}
