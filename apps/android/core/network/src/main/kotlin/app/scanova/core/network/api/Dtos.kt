package app.scanova.core.network.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Wire shapes from docs/ARCHITECTURE.md §7. Field names are the contract.
// Classes that carry credentials override toString so they cannot be logged.

/** The envelope every JSON response uses: exactly one of [data] and [error] is set. */
@Serializable
data class Envelope<T>(
    val data: T? = null,
    val error: ErrorDto? = null,
    val meta: MetaDto? = null,
)

@Serializable
data class ErrorDto(
    val code: String? = null,
    val message: String? = null,
    val details: JsonElement? = null,
)

@Serializable
data class MetaDto(
    val nextCursor: String? = null,
)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val name: String,
    val userType: String,
    val status: String,
    val mustChangePassword: Boolean = false,
    val storageUsedBytes: Long = 0,
    val storageQuotaBytes: Long? = null,
    /** When the recovery code was made; null while there is none, and on servers without recovery codes. */
    val recoveryCodeCreatedAt: String? = null,
    val createdAt: String,
)

@Serializable
data class TokensDto(
    val accessToken: String,
    val accessTokenExpiresAt: String,
    val refreshToken: String,
    val refreshTokenExpiresAt: String,
    val user: UserDto,
) {
    override fun toString(): String = "TokensDto(redacted)"
}

@Serializable
data class SessionDto(
    val id: String,
    val deviceName: String? = null,
    val platform: String? = null,
    val model: String? = null,
    val createdAt: String,
    val lastUsedAt: String? = null,
    val current: Boolean = false,
)

@Serializable
data class DocumentDto(
    val id: String,
    val title: String,
    val tags: List<String> = emptyList(),
    val pageCount: Int = 0,
    val sizeBytes: Long? = null,
    val contentSha256: String? = null,
    val status: String,
    val ocrStatus: String = "NONE",
    val hasSearchablePdf: Boolean = false,
    val capturedAt: String,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
    /** Null for none, and on servers without folders (then [favorite] is missing too). */
    val folder: String? = null,
    /** Null only on servers from before folders, favourites and the trash. */
    val favorite: Boolean? = null,
    val trashedAt: String? = null,
    /** Last change to the page list or a page's original; absent on servers without page backup. */
    val pagesUpdatedAt: String? = null,
    /** Empty for none. Null only on servers from before notes and reminders. */
    val note: String? = null,
    /** Null for none, and on servers without reminders (then [note] is missing too). */
    val reminder: DocumentReminderDto? = null,
    /** In the private folder. Null only on servers from before it. */
    val private: Boolean? = null,
)

/** What to remember about a document. */
@Serializable
data class DocumentReminderDto(
    /** `yyyy-MM-dd`. */
    val date: String,
    /** `DUE`, `EXPIRY` or `OTHER`; a newer server may know more. */
    val kind: String,
    /** How many days earlier to speak up already; 0 for on the day only. */
    val daysBefore: Int = 0,
)

/** One page of `PUT documents/:id/pages`. [edit] is the page's recipe as JSON, left out when there is none. */
@Serializable
data class PageInputDto(
    val id: String,
    val position: Int,
    val width: Int,
    val height: Int,
    val edit: JsonElement? = null,
)

@Serializable
data class ReplacePagesRequest(val pages: List<PageInputDto>)

@Serializable
data class DocumentPageDto(
    val id: String,
    val position: Int,
    val width: Int,
    val height: Int,
    val edit: JsonElement? = null,
    val hasOriginal: Boolean = false,
    val originalSha256: String? = null,
    val originalSizeBytes: Long? = null,
    val updatedAt: String,
)

/** `GET` / `PUT documents/:id/pages`: the page list in order. */
@Serializable
data class DocumentPagesDto(
    val pagesUpdatedAt: String? = null,
    val pages: List<DocumentPageDto> = emptyList(),
)

@Serializable
data class ServerInfoDto(
    val name: String,
    val apiVersion: String,
    val serverVersion: String,
    val features: ServerFeaturesDto = ServerFeaturesDto(),
)

@Serializable
data class ServerFeaturesDto(
    val serverOcr: Boolean = false,
    val ai: Boolean = false,
    /** The server accepts new accounts from the app (`POST auth/register`). */
    val signup: Boolean = false,
    /** Recovery codes: `POST me/recovery-code` and `POST auth/recover`. */
    val recovery: Boolean = false,
    /** People can delete their own account: `POST me/delete`. */
    val accountDeletion: Boolean = false,
    /** Links and shared folders: `links`, `shared-folders` and `invitations`. */
    val sharing: Boolean = false,
)

@Serializable
data class DeviceDto(
    val name: String,
    val platform: String = "android",
    val model: String,
    val appVersion: String,
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    val client: String = "mobile",
    val device: DeviceDto,
) {
    override fun toString(): String = "LoginRequest(redacted)"
}

@Serializable
data class RegisterRequest(
    val email: String,
    val name: String,
    val password: String,
    val client: String = "mobile",
    val device: DeviceDto,
) {
    override fun toString(): String = "RegisterRequest(redacted)"
}

/** `POST auth/recover`: a new password for an account whose password was forgotten. */
@Serializable
data class RecoverRequest(
    val email: String,
    val recoveryCode: String,
    val newPassword: String,
    val client: String = "mobile",
    val device: DeviceDto,
) {
    override fun toString(): String = "RecoverRequest(redacted)"
}

/** Signed in again. The code that was used is spent; [recoveryCode] is the next one, sent only here. */
@Serializable
data class RecoveredDto(val tokens: TokensDto, val recoveryCode: String) {
    override fun toString(): String = "RecoveredDto(redacted)"
}

@Serializable
data class CreateRecoveryCodeRequest(val currentPassword: String) {
    override fun toString(): String = "CreateRecoveryCodeRequest(redacted)"
}

/** `POST me/delete`: the account and everything in it, for good. */
@Serializable
data class DeleteAccountRequest(val currentPassword: String) {
    override fun toString(): String = "DeleteAccountRequest(redacted)"
}

/** `POST me/recovery-code`: a new code, sent only here. */
@Serializable
data class RecoveryCodeDto(val code: String, val createdAt: String) {
    override fun toString(): String = "RecoveryCodeDto(redacted)"
}

@Serializable
data class RefreshTokenRequest(val refreshToken: String) {
    override fun toString(): String = "RefreshTokenRequest(redacted)"
}

@Serializable
data class UpdateProfileRequest(val name: String)

@Serializable
data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
) {
    override fun toString(): String = "ChangePasswordRequest(redacted)"
}

@Serializable
data class CreateDocumentRequest(
    val id: String,
    val title: String,
    val pageCount: Int,
    val capturedAt: String,
    val tags: List<String>? = null,
    val folder: String? = null,
    val favorite: Boolean? = null,
    val note: String? = null,
    val reminder: DocumentReminderDto? = null,
    val private: Boolean? = null,
    val clientOcrText: String? = null,
)

@Serializable
data class UpdateDocumentRequest(
    val title: String? = null,
    val tags: List<String>? = null,
    /** An empty name takes the document out of its folder. */
    val folder: String? = null,
    val favorite: Boolean? = null,
    /** Moves the document to the trash, or back. */
    val trashed: Boolean? = null,
    /** An empty note removes it. */
    val note: String? = null,
    /** A [DocumentReminderDto] as JSON, or `JsonNull` to remove the reminder; left out when null. */
    val reminder: JsonElement? = null,
    /** Moves the document into the private folder, or out of it. */
    val private: Boolean? = null,
)

@Serializable
data class SuccessDto(val success: Boolean = true)

/**
 * `GET /ai/runtime?group=`: one of the owner's server AI switches (§11.8), `text`
 * or `image` (page clean-up). States are strings: newer servers may add some. A
 * server from before the image switch ignores `group` and answers `text`
 * without saying so, hence the default.
 */
@Serializable
data class AiRuntimeDto(
    val group: String = "text",
    val state: String,
    val on: Boolean,
    val models: List<AiModelDto> = emptyList(),
    val autoOffAt: String? = null,
    val autoOffMinutes: Int = 15,
    val heartbeatSeconds: Int = 60,
    val memory: AiMemoryDto = AiMemoryDto(),
)

@Serializable
data class AiModelDto(val role: String, val name: String, val state: String)

@Serializable
data class AiMemoryDto(val availableBytes: Long? = null, val neededBytes: Long? = null)

@Serializable
data class SetAiRuntimeRequest(val on: Boolean)

@Serializable
data class DocumentTextDto(
    val text: String,
    val source: String,
)
