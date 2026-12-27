package app.scanova.core.network.api

import kotlinx.serialization.Serializable

// Links and shared folders (docs/ARCHITECTURE.md §5.6, §7.3). Addresses hold a
// secret: the classes that carry one override toString so they cannot be logged.

@Serializable
data class CreateLinkRequest(val documentIds: List<String>, val days: Int, val password: String? = null) {
    override fun toString(): String = "CreateLinkRequest(redacted)"
}

@Serializable
data class LinkDocumentDto(val id: String, val title: String)

@Serializable
data class ShareLinkDto(
    val id: String,
    val url: String,
    val documents: List<LinkDocumentDto> = emptyList(),
    val hasPassword: Boolean = false,
    /** Too many wrong passwords: nobody can open it any more. */
    val stopped: Boolean = false,
    val openCount: Int = 0,
    val lastOpenedAt: String? = null,
    val expiresAt: String,
    val createdAt: String,
) {
    override fun toString(): String = "ShareLinkDto(redacted)"
}

@Serializable
data class SharedFolderDto(
    val id: String,
    val name: String,
    /** `OWNER`, `CONTRIBUTOR` or `VIEWER`. */
    val access: String,
    val ownerName: String,
    val peopleCount: Int = 1,
    val documentCount: Int = 0,
    val createdAt: String,
)

@Serializable
data class SharedFolderNameRequest(val name: String)

@Serializable
data class SharedFolderMemberDto(
    val id: String,
    val name: String,
    /** Only sent to the folder's owner. */
    val email: String? = null,
    val role: String,
    val isYou: Boolean = false,
    val joinedAt: String,
)

@Serializable
data class SharedFolderInvitationDto(val id: String, val role: String, val expiresAt: String, val createdAt: String)

/** The owner is in [ownerName], not in [members]. */
@Serializable
data class SharedFolderPeopleDto(
    val ownerName: String,
    val members: List<SharedFolderMemberDto> = emptyList(),
    val invitations: List<SharedFolderInvitationDto> = emptyList(),
)

@Serializable
data class CreateInvitationRequest(val role: String)

/** The only answer with the invitation's address: the server cannot show it again. */
@Serializable
data class CreatedInvitationDto(val id: String, val role: String, val expiresAt: String, val url: String) {
    override fun toString(): String = "CreatedInvitationDto(redacted)"
}

@Serializable
data class InvitationSecretRequest(val secret: String) {
    override fun toString(): String = "InvitationSecretRequest(redacted)"
}

@Serializable
data class InvitationPreviewDto(
    val folderName: String,
    val ownerName: String,
    val role: String,
    val alreadyIn: Boolean = false,
    val expiresAt: String,
)

/** A document in a shared folder: never its note, tags, reminder or folder. */
@Serializable
data class FolderDocumentDto(
    val id: String,
    val title: String,
    val pageCount: Int = 0,
    val sizeBytes: Long = 0,
    val hasPreview: Boolean = false,
    val sharedBy: String,
    val isYours: Boolean = false,
    val capturedAt: String,
    val addedAt: String,
    val contentSha256: String,
)

@Serializable
data class AddFolderDocumentsRequest(val documentIds: List<String>)
