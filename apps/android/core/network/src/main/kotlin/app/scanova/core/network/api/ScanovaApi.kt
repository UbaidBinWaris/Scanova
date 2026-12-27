package app.scanova.core.network.api

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** Marks a call that must be sent without the bearer token. Stripped before sending. */
internal const val NO_AUTH_HEADER = "X-Scanova-No-Auth"
private const val NO_AUTH = "$NO_AUTH_HEADER: 1"

/**
 * The client API (docs/ARCHITECTURE.md §7.3), relative to `https://<host>/api/v1/`.
 * Every call returns the raw HTTP response so the envelope, status and headers
 * can be mapped in one place ([ApiCallExecutor]).
 */
internal interface ScanovaApi {

    @Headers(NO_AUTH)
    @GET("server-info")
    suspend fun serverInfo(): Response<Envelope<ServerInfoDto>>

    @Headers(NO_AUTH)
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<Envelope<TokensDto>>

    @Headers(NO_AUTH)
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<Envelope<TokensDto>>

    @Headers(NO_AUTH)
    @POST("auth/recover")
    suspend fun recover(@Body body: RecoverRequest): Response<Envelope<RecoveredDto>>

    @Headers(NO_AUTH)
    @POST("auth/logout")
    suspend fun logout(@Body body: RefreshTokenRequest): Response<Envelope<SuccessDto>>

    @GET("me")
    suspend fun me(): Response<Envelope<UserDto>>

    @PATCH("me")
    suspend fun updateProfile(@Body body: UpdateProfileRequest): Response<Envelope<UserDto>>

    @POST("me/password")
    suspend fun changePassword(@Body body: ChangePasswordRequest): Response<Envelope<TokensDto>>

    @POST("me/recovery-code")
    suspend fun createRecoveryCode(@Body body: CreateRecoveryCodeRequest): Response<Envelope<RecoveryCodeDto>>

    @POST("me/delete")
    suspend fun deleteAccount(@Body body: DeleteAccountRequest): Response<Envelope<SuccessDto>>

    @GET("ai/runtime")
    suspend fun aiRuntime(@Query("group") group: String): Response<Envelope<AiRuntimeDto>>

    @PUT("ai/runtime")
    suspend fun setAiRuntime(@Query("group") group: String, @Body body: SetAiRuntimeRequest): Response<Envelope<AiRuntimeDto>>

    @POST("ai/runtime/heartbeat")
    suspend fun aiRuntimeHeartbeat(@Query("group") group: String): Response<Envelope<AiRuntimeDto>>

    /** Page clean-up (owners, while it is on): the flattened page as JPEG in, the cleaned JPEG out, not enveloped. */
    @POST("ai/images/enhance")
    suspend fun enhancePage(@Body body: RequestBody): Response<ResponseBody>

    @GET("me/sessions")
    suspend fun sessions(): Response<Envelope<List<SessionDto>>>

    @DELETE("me/sessions/{id}")
    suspend fun revokeSession(@Path("id") id: String): Response<Envelope<SuccessDto>>

    @GET("documents")
    suspend fun listDocuments(
        @Query("limit") limit: Int,
        @Query("cursor") cursor: String?,
        @Query("updatedSince") updatedSince: String?,
    ): Response<Envelope<List<DocumentDto>>>

    @POST("documents")
    suspend fun createDocument(@Body body: CreateDocumentRequest): Response<Envelope<DocumentDto>>

    @PATCH("documents/{id}")
    suspend fun updateDocument(
        @Path("id") id: String,
        @Body body: UpdateDocumentRequest,
    ): Response<Envelope<DocumentDto>>

    @DELETE("documents/{id}")
    suspend fun deleteDocument(@Path("id") id: String): Response<Envelope<SuccessDto>>

    @GET("documents/{id}/text")
    suspend fun documentText(@Path("id") id: String): Response<Envelope<DocumentTextDto>>

    @PUT("documents/{id}/file")
    suspend fun uploadFile(
        @Path("id") id: String,
        @Header("X-Content-SHA256") sha256Hex: String,
        @Body body: RequestBody,
    ): Response<Envelope<DocumentDto>>

    @Streaming
    @GET("documents/{id}/file")
    suspend fun downloadFile(
        @Path("id") id: String,
        @Query("variant") variant: String,
    ): Response<ResponseBody>

    @GET("documents/{id}/pages")
    suspend fun documentPages(@Path("id") id: String): Response<Envelope<DocumentPagesDto>>

    @PUT("documents/{id}/pages")
    suspend fun replacePages(
        @Path("id") id: String,
        @Body body: ReplacePagesRequest,
    ): Response<Envelope<DocumentPagesDto>>

    @PUT("documents/{id}/pages/{pageId}/original")
    suspend fun uploadPageOriginal(
        @Path("id") id: String,
        @Path("pageId") pageId: String,
        @Header("X-Content-SHA256") sha256Hex: String,
        @Body body: RequestBody,
    ): Response<Envelope<DocumentPageDto>>

    @Streaming
    @GET("documents/{id}/pages/{pageId}/original")
    suspend fun downloadPageOriginal(
        @Path("id") id: String,
        @Path("pageId") pageId: String,
    ): Response<ResponseBody>

    // ── Links and shared folders (§5.6) ─────────────────────────────────────

    @GET("links")
    suspend fun links(): Response<Envelope<List<ShareLinkDto>>>

    @POST("links")
    suspend fun createLink(@Body body: CreateLinkRequest): Response<Envelope<ShareLinkDto>>

    @DELETE("links/{id}")
    suspend fun endLink(@Path("id") id: String): Response<Envelope<SuccessDto>>

    @GET("shared-folders")
    suspend fun sharedFolders(): Response<Envelope<List<SharedFolderDto>>>

    @POST("shared-folders")
    suspend fun createSharedFolder(@Body body: SharedFolderNameRequest): Response<Envelope<SharedFolderDto>>

    @GET("shared-folders/{id}")
    suspend fun sharedFolder(@Path("id") id: String): Response<Envelope<SharedFolderDto>>

    @PATCH("shared-folders/{id}")
    suspend fun renameSharedFolder(
        @Path("id") id: String,
        @Body body: SharedFolderNameRequest,
    ): Response<Envelope<SharedFolderDto>>

    @DELETE("shared-folders/{id}")
    suspend fun deleteSharedFolder(@Path("id") id: String): Response<Envelope<SuccessDto>>

    @POST("shared-folders/{id}/leave")
    suspend fun leaveSharedFolder(@Path("id") id: String): Response<Envelope<SuccessDto>>

    @GET("shared-folders/{id}/people")
    suspend fun sharedFolderPeople(@Path("id") id: String): Response<Envelope<SharedFolderPeopleDto>>

    @DELETE("shared-folders/{id}/members/{memberId}")
    suspend fun removeFolderMember(
        @Path("id") id: String,
        @Path("memberId") memberId: String,
    ): Response<Envelope<SuccessDto>>

    @POST("shared-folders/{id}/invitations")
    suspend fun inviteToFolder(
        @Path("id") id: String,
        @Body body: CreateInvitationRequest,
    ): Response<Envelope<CreatedInvitationDto>>

    @DELETE("shared-folders/{id}/invitations/{invitationId}")
    suspend fun withdrawInvitation(
        @Path("id") id: String,
        @Path("invitationId") invitationId: String,
    ): Response<Envelope<SuccessDto>>

    @GET("shared-folders/{id}/documents")
    suspend fun folderDocuments(@Path("id") id: String): Response<Envelope<List<FolderDocumentDto>>>

    @POST("shared-folders/{id}/documents")
    suspend fun addFolderDocuments(
        @Path("id") id: String,
        @Body body: AddFolderDocumentsRequest,
    ): Response<Envelope<SuccessDto>>

    @DELETE("shared-folders/{id}/documents/{documentId}")
    suspend fun removeFolderDocument(
        @Path("id") id: String,
        @Path("documentId") documentId: String,
    ): Response<Envelope<SuccessDto>>

    @Streaming
    @GET("shared-folders/{id}/documents/{documentId}/file")
    suspend fun folderDocumentFile(
        @Path("id") id: String,
        @Path("documentId") documentId: String,
    ): Response<ResponseBody>

    @GET("shared-folders/{id}/documents/{documentId}/preview")
    suspend fun folderDocumentPreview(
        @Path("id") id: String,
        @Path("documentId") documentId: String,
    ): Response<ResponseBody>

    @POST("invitations/{id}/look")
    suspend fun lookAtInvitation(
        @Path("id") id: String,
        @Body body: InvitationSecretRequest,
    ): Response<Envelope<InvitationPreviewDto>>

    @POST("invitations/{id}/accept")
    suspend fun acceptInvitation(
        @Path("id") id: String,
        @Body body: InvitationSecretRequest,
    ): Response<Envelope<SharedFolderDto>>

    // ── App updates: static files served by the edge next to the API (not enveloped) ──

    /** The newest published Android build. 404 while none has been published. */
    @GET("/downloads/android/latest.json")
    suspend fun latestAndroidRelease(): Response<ResponseBody>

    @Streaming
    @GET("/downloads/android/{file}")
    suspend fun downloadAndroidBuild(@Path("file") file: String): Response<ResponseBody>
}
