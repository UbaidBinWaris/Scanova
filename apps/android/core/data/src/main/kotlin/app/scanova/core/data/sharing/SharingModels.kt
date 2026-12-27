package app.scanova.core.data.sharing

import java.time.Instant

/** What someone may do in a shared folder. The names are the server's. */
enum class FolderAccess {
    /** The person who made the folder. */
    OWNER,

    /** Looks at documents and puts own ones in. */
    CONTRIBUTOR,

    /** Looks at documents. */
    VIEWER,
    ;

    val canAdd: Boolean get() = this != VIEWER

    companion object {
        /** The access called [name]; one a newer server may have added counts as the least, [VIEWER]. */
        fun of(name: String): FolderAccess = entries.firstOrNull { it.name == name } ?: VIEWER
    }
}

/** One of the own documents, as a link shows it. */
data class LinkedDocument(val id: String, val title: String)

/** A link to some of the own documents, for people without an account. */
data class ShareLink(
    val id: String,
    /** The complete address, secret included. */
    val address: String,
    /** The documents it still shows, in order. */
    val documents: List<LinkedDocument>,
    val hasPassword: Boolean,
    /** Too many wrong passwords: nobody can open it any more. */
    val stopped: Boolean,
    val openCount: Int,
    val expiresAt: Instant?,
) {
    override fun toString(): String = "ShareLink($id)"
}

data class SharedFolder(
    val id: String,
    val name: String,
    /** What the signed-in person may do in it. */
    val access: FolderAccess,
    val ownerName: String,
    /** Everybody in it, the owner included. */
    val peopleCount: Int,
    val documentCount: Int,
)

data class FolderMember(
    val id: String,
    val name: String,
    /** Only the folder's owner is told; null for everyone else. */
    val email: String?,
    val access: FolderAccess,
    val isYou: Boolean,
)

/** An invitation nobody has used yet. */
data class OpenInvitation(val id: String, val access: FolderAccess, val expiresAt: Instant?)

data class FolderPeople(
    val ownerName: String,
    /** Everyone but the owner. */
    val members: List<FolderMember>,
    /** Empty for everyone but the owner. */
    val invitations: List<OpenInvitation>,
)

/** A document in a shared folder. It may belong to someone else, and then lives on the server only. */
data class FolderDocument(
    val id: String,
    val title: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val hasPreview: Boolean,
    val sharedBy: String,
    val isYours: Boolean,
    val capturedAt: Instant?,
    /** SHA-256 of the PDF. */
    val contentSha256: String,
)

/** Everything a shared folder's screen shows. */
data class FolderContents(
    val folder: SharedFolder,
    val documents: List<FolderDocument>,
    val people: FolderPeople,
)

/** An invitation that was just made. Its address is shown once: the server does not keep it. */
data class NewInvitation(val access: FolderAccess, val address: String, val expiresAt: Instant?) {
    override fun toString(): String = "NewInvitation(redacted)"
}

data class InvitationPreview(
    val folderName: String,
    val ownerName: String,
    val access: FolderAccess,
    /** The signed-in person is in this folder already. */
    val alreadyIn: Boolean,
    val expiresAt: Instant?,
)

/** Whether links and shared folders can be used right now. */
enum class SharingState {
    /** The server does not have them (or has not been asked yet). */
    UNSUPPORTED,

    /** They need an account, and nobody is signed in. */
    SIGNED_OUT,
    READY,
}
