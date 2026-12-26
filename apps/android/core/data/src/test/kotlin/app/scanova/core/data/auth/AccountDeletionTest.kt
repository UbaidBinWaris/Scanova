package app.scanova.core.data.auth

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.backup.BackupRepository
import app.scanova.core.data.storage.StoredOriginal
import app.scanova.core.data.sync.SyncScheduler
import app.scanova.core.database.entity.DocumentEntity
import app.scanova.core.database.entity.LocalSyncState
import app.scanova.core.database.entity.PageEntity
import app.scanova.core.security.store.EncryptedKeyValueStore
import app.scanova.core.security.store.StoredTokens
import app.scanova.core.security.store.TokenStore
import com.google.crypto.tink.Aead
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private object Unconfined : AppDispatchers {
    override val main: CoroutineDispatcher = Dispatchers.Unconfined
    override val io: CoroutineDispatcher = Dispatchers.Unconfined
    override val default: CoroutineDispatcher = Dispatchers.Unconfined
}

/** The store's file is not the subject here, so it stays readable. */
private object NoEncryption : Aead {
    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray = plaintext.copyOf()

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray = ciphertext.copyOf()
}

class AccountDeletionTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** What happened, in order. */
    private val events = mutableListOf<String>()

    private val tokens = object : TokenStore {
        private val stored = MutableStateFlow<StoredTokens?>(StoredTokens("a", 0, "r", 0))

        override fun current(): StoredTokens? = stored.value

        override fun save(tokens: StoredTokens) {
            stored.value = tokens
        }

        override fun clear() {
            if (stored.value != null) events += "signed out"
            stored.value = null
        }

        override fun observeSignedIn(): Flow<Boolean> = stored.map { it != null }
    }

    private val scheduler = object : SyncScheduler {
        var running = true

        override fun requestSync() {
            running = true
        }

        override fun startPeriodicSync() {
            running = true
        }

        override fun cancelAll() {
            running = false
        }
    }

    private val documents = object : AccountDocuments {
        /** Set: something is missing, so the account may not be deleted. */
        var missing: DeletionResult.Failed? = null
        var detachFails = false

        /** Set: fetching waits for this. */
        var fetching: CompletableDeferred<Unit>? = null

        override suspend fun whenAllHere(
            onProgress: (DeletionProgress) -> Unit,
            deleteAccount: suspend () -> AppResult<Unit>,
        ): DeletionResult {
            events += "fetch"
            fetching?.await()
            missing?.let { return it }
            return withContext(NonCancellable) {
                when (val answer = deleteAccount()) {
                    is AppResult.Success -> DeletionResult.Deleted
                    is AppResult.Failure -> DeletionResult.Failed(answer.error)
                }
            }
        }

        override suspend fun detach() {
            if (detachFails) throw IOException("disk")
            events += "detach"
        }

        override suspend fun erase() {
            events += "erase"
        }
    }

    private lateinit var values: EncryptedKeyValueStore
    private lateinit var end: AccountEnd
    private lateinit var deletion: AccountDeletion

    /** The server's answers, one per request. */
    private val answers = mutableListOf<() -> AppResult<Unit>>()

    @Before
    fun setUp() {
        values = EncryptedKeyValueStore(folder.root.resolve("values"), NoEncryption)
        values.edit {
            it[SessionKeys.USER] = "{}"
            it[SessionKeys.LAST_USER_ID] = "u1"
            it[BackupRepository.KEY_LAST_BACKUP] = "1"
            it["settings.theme"] = "DARK"
        }
        end = AccountEnd(values, documents, scheduler)
        deletion = AccountDeletionImpl(
            askServer = { password ->
                events += "ask $password"
                answers.removeAt(0)()
            },
            tokenStore = tokens,
            accountEnd = end,
            documents = documents,
            syncScheduler = scheduler,
            dispatchers = Unconfined,
        )
    }

    private fun answer(result: AppResult<Unit>) {
        answers += { result }
    }

    private fun failure(error: AppError) = AppResult.Failure(error)

    private suspend fun delete(keep: Boolean) = deletion.delete("pw", keepDocuments = keep) {}

    private fun assertForgotten() {
        assertNull(values.get(SessionKeys.USER))
        assertNull(values.get(SessionKeys.LAST_USER_ID))
        assertNull(values.get(BackupRepository.KEY_LAST_BACKUP))
        assertNull(end.asked())
        assertEquals("DARK", values.get("settings.theme"))
    }

    @Test
    fun `without keeping, the server goes first and then the phone`() = runTest {
        answer(AppResult.Success(Unit))
        assertEquals(DeletionResult.Deleted, delete(keep = false))
        assertEquals(listOf("ask pw", "signed out", "erase"), events)
        assertForgotten()
    }

    @Test
    fun `keeping fetches first, and makes the documents the phone's own at the end`() = runTest {
        answer(AppResult.Success(Unit))
        assertEquals(DeletionResult.Deleted, delete(keep = true))
        assertEquals(listOf("fetch", "ask pw", "signed out", "detach"), events)
        assertForgotten()
        // Text is still read in the background.
        assertTrue(scheduler.running)
    }

    @Test
    fun `a document that cannot be fetched leaves the account alone`() = runTest {
        val missing = DeletionResult.Failed(AppError.LocalStorage, "Lease")
        documents.missing = missing
        assertEquals(missing, delete(keep = true))
        assertEquals(listOf("fetch"), events)
        assertNull(end.asked())
        assertNotNull(tokens.current())
        assertTrue(scheduler.running)
    }

    @Test
    fun `a wrong password changes nothing`() = runTest {
        val wrong = AppError.Api(ApiErrorCode.INVALID_CREDENTIALS, 401)
        answer(failure(wrong))
        assertEquals(DeletionResult.Failed(wrong), delete(keep = false))
        assertNull(end.asked())
        assertNotNull(tokens.current())
        assertEquals("u1", values.get(SessionKeys.LAST_USER_ID))
        assertTrue(scheduler.running)
    }

    @Test
    fun `when the answer is lost it is remembered what the user wanted`() = runTest {
        answer(failure(AppError.NoConnection))
        assertEquals(DeletionResult.Failed(AppError.NoConnection), delete(keep = true))
        assertEquals(AfterDeletion.KEEP, end.asked())
        assertNotNull(tokens.current())
    }

    @Test
    fun `trying again after a lost answer finds the account gone`() = runTest {
        answer(failure(AppError.NoConnection))
        answers += {
            // What the network layer does when the server no longer knows the session.
            tokens.clear()
            failure(AppError.Api(ApiErrorCode.SESSION_REVOKED, 401))
        }
        delete(keep = true)
        events.clear()
        assertEquals(DeletionResult.Deleted, delete(keep = true))
        assertEquals(listOf("fetch", "ask pw", "signed out", "detach"), events)
        assertForgotten()
    }

    @Test
    fun `fetching can already find that out`() = runTest {
        answer(failure(AppError.Api(ApiErrorCode.INTERNAL_ERROR, 500)))
        delete(keep = true)
        tokens.clear()
        documents.missing = DeletionResult.Failed(AppError.SignedOut)
        events.clear()
        assertEquals(DeletionResult.Deleted, delete(keep = true))
        assertEquals(listOf("fetch", "detach"), events)
    }

    @Test
    fun `trying again after a lost answer can also find the account still there`() = runTest {
        answer(failure(AppError.NoConnection))
        val wrong = AppError.Api(ApiErrorCode.INVALID_CREDENTIALS, 401)
        answer(failure(wrong))
        delete(keep = false)
        assertEquals(DeletionResult.Failed(wrong), delete(keep = false))
        assertNull(end.asked())
        assertNotNull(tokens.current())
    }

    @Test
    fun `a session that ended for another reason deletes nothing here`() = runTest {
        val revoked = AppError.Api(ApiErrorCode.SESSION_REVOKED, 401)
        answers += {
            tokens.clear()
            failure(revoked)
        }
        assertEquals(DeletionResult.Failed(revoked), delete(keep = false))
        assertEquals(listOf("ask pw", "signed out"), events)
        assertNull(end.asked())
    }

    @Test
    fun `stopping while documents are fetched asks nothing of the server`() = runTest {
        documents.fetching = CompletableDeferred()
        val work = launch(Dispatchers.Unconfined) { delete(keep = true) }
        work.cancel()
        work.join()
        assertEquals(listOf("fetch"), events)
        assertNull(end.asked())
        assertTrue(scheduler.running)
    }

    @Test
    fun `what could not be finished is finished at the next start`() = runTest {
        documents.detachFails = true
        answer(AppResult.Success(Unit))
        // The account is gone, so that is the answer.
        assertEquals(DeletionResult.Deleted, delete(keep = true))
        assertEquals(AfterDeletion.KEEP, end.asked())

        documents.detachFails = false
        events.clear()
        deletion.finishInterrupted()
        assertEquals(listOf("detach"), events)
        assertForgotten()

        events.clear()
        deletion.finishInterrupted()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a start with a session leaves the documents alone`() = runTest {
        end.remember(AfterDeletion.ERASE)
        deletion.finishInterrupted()
        assertEquals(emptyList<String>(), events)
        assertEquals(AfterDeletion.ERASE, end.asked())
    }
}

class DetachedDocumentTest {

    private val synced = DocumentEntity(
        id = "old",
        title = "Lease",
        tags = "rent",
        pageCount = 1,
        sizeBytes = 10,
        contentSha256 = "original",
        capturedAt = 1,
        createdAt = 2,
        updatedAt = 3,
        ocrText = "text",
        pdfFile = "pdf/old.pdf",
        syncState = LocalSyncState.SYNCED,
        remoteCreated = true,
        fileUploaded = true,
        metadataDirty = true,
        ocrStatus = "DONE",
        hasSearchablePdf = true,
        lastErrorCode = "X",
        syncAttempts = 3,
        remotePagesUpdatedAt = "2026-12-26T09:00:00.000Z",
        folder = "Home",
        favorite = true,
        note = "Signed",
        reminderDate = "2027-01-31",
        reminderKind = "EXPIRY",
        reminderNotifiedOn = "2027-01-01",
    )

    @Test
    fun `a detached document is like a new scan, with everything the user gave it`() {
        val detached = synced.detached("new", StoredOriginal("pdf/old.pdf", "searchable", 12))
        assertEquals(
            synced.copy(
                id = "new",
                // The file as it is here: the next account's server checks both.
                sizeBytes = 12,
                contentSha256 = "searchable",
                syncState = LocalSyncState.LOCAL_ONLY,
                remoteCreated = false,
                fileUploaded = false,
                metadataDirty = false,
                ocrStatus = "NONE",
                hasSearchablePdf = false,
                lastErrorCode = null,
                syncAttempts = 0,
                pagesDirty = true,
                remotePagesUpdatedAt = null,
            ),
            detached,
        )
        assertEquals("original", synced.detached("new", pdf = null).contentSha256)
    }

    @Test
    fun `a page keeps its original only when it is here`() {
        val page = PageEntity(
            id = "p",
            documentId = "old",
            position = 0,
            imageFile = "pages/p.jpg",
            width = 1,
            height = 1,
            ocrText = "",
            originalFile = "originals/p.jpg",
            originalSha256 = "sha",
            originalSizeBytes = 5,
            originalUploaded = true,
        )
        assertEquals(page.copy(id = "q", documentId = "new", originalUploaded = false), page.detached("q", "new"))
        val without = page.copy(originalFile = null).detached("q", "new")
        assertNull(without.originalSha256)
        assertNull(without.originalSizeBytes)
    }
}
