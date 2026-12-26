package app.scanova.core.data.auth

import app.scanova.core.common.coroutines.AppDispatchers
import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.ApiErrorCode
import app.scanova.core.common.result.AppError
import app.scanova.core.common.result.AppResult
import app.scanova.core.data.backup.BackupRepository
import app.scanova.core.data.sync.SyncScheduler
import app.scanova.core.security.store.EncryptedKeyValueStore
import app.scanova.core.security.store.TokenStore
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What deleting the account is busy with. */
sealed interface DeletionProgress {
    /** Getting what is only on the server; [left] things to go. */
    data class Fetching(val left: Int) : DeletionProgress

    /** Making sure that the documents can be opened here; [left] to go. */
    data class Checking(val left: Int) : DeletionProgress

    /** The server has been asked: this can no longer be stopped. */
    data object Deleting : DeletionProgress
}

sealed interface DeletionResult {
    data object Deleted : DeletionResult

    /**
     * The account is still there, as far as the phone knows.
     * [document]: the title of the document that could not be brought to this phone, when that is why.
     */
    data class Failed(val error: AppError, val document: String? = null) : DeletionResult
}

/** Deleting one's own account, for good. */
interface AccountDeletion {
    /**
     * Deletes the account on the server and signs this phone out. With [keepDocuments] the
     * documents stay on this phone, all of them: the account is not touched before every one is
     * here and can be opened. Without it they go from here too.
     *
     * Can be cancelled until [DeletionProgress.Deleting]. That one is reported just before the
     * server is asked: an exception from [onProgress] still stops it there. A wrong password is an
     * [AppError.Api] with [ApiErrorCode.INVALID_CREDENTIALS].
     */
    suspend fun delete(
        currentPassword: String,
        keepDocuments: Boolean,
        onProgress: (DeletionProgress) -> Unit,
    ): DeletionResult

    /** Finishes this phone's part of a deletion that was cut off. Run at every start. */
    suspend fun finishInterrupted()
}

/** What the user wants to happen to the documents on this phone. */
internal enum class AfterDeletion { KEEP, ERASE }

/** Names of what the phone remembers about the session. */
internal object SessionKeys {
    const val USER = "session.user"
    const val LAST_USER_ID = "session.last_user_id"
}

/**
 * This phone's part of deleting the account. That the server was asked is written down before it
 * is asked: when the answer gets lost, or the app is closed at that moment, nothing here may
 * mistake the documents the user wanted to keep for those of a stranger and erase them.
 */
internal class AccountEnd(
    private val values: EncryptedKeyValueStore,
    private val documents: AccountDocuments,
    private val syncScheduler: SyncScheduler,
) {
    private val mutex = Mutex()

    /** What to do, when the server was asked to delete the account and it is not known what came of it. */
    fun asked(): AfterDeletion? = values.get(KEY)?.let { stored -> AfterDeletion.entries.firstOrNull { it.name == stored } }

    fun remember(after: AfterDeletion) = values.put(KEY, after.name)

    /** The account is still there. */
    fun forget() {
        if (values.get(KEY) != null) values.remove(KEY)
    }

    /** The account is gone: does [after] with the documents, and forgets who was signed in. */
    suspend fun carryOut(after: AfterDeletion) = mutex.withLock {
        syncScheduler.cancelAll()
        when (after) {
            AfterDeletion.KEEP -> documents.detach()
            AfterDeletion.ERASE -> documents.erase()
        }
        // Last: cut off before this, all of it is done again.
        values.edit { stored ->
            stored.remove(SessionKeys.USER)
            stored.remove(SessionKeys.LAST_USER_ID)
            stored.remove(BackupRepository.KEY_LAST_BACKUP)
            stored.remove(KEY)
        }
        // Text is still read in the background; the sync itself has nothing to do without a session.
        if (after == AfterDeletion.KEEP) syncScheduler.requestSync()
    }

    private companion object {
        const val KEY = "session.deletion_asked"
    }
}

internal class AccountDeletionImpl(
    private val askServer: suspend (currentPassword: String) -> AppResult<Unit>,
    private val tokenStore: TokenStore,
    private val accountEnd: AccountEnd,
    private val documents: AccountDocuments,
    private val syncScheduler: SyncScheduler,
    private val dispatchers: AppDispatchers,
) : AccountDeletion {

    override suspend fun delete(
        currentPassword: String,
        keepDocuments: Boolean,
        onProgress: (DeletionProgress) -> Unit,
    ): DeletionResult = withContext(dispatchers.io) {
        val after = if (keepDocuments) AfterDeletion.KEEP else AfterDeletion.ERASE
        // The answer to an earlier try never arrived. If the session is gone now, that try worked.
        val askedBefore = accountEnd.asked() != null
        var deleted = false
        val ask: suspend () -> AppResult<Unit> = {
            accountEnd.remember(after)
            val answer = askServer(currentPassword)
            when (answer) {
                is AppResult.Success -> deleted = true
                is AppResult.Failure -> if (answer.error.isRefusal(askedBefore)) accountEnd.forget()
            }
            answer
        }
        syncScheduler.cancelAll()
        try {
            val result = if (keepDocuments) documents.whenAllHere(onProgress, ask) else askNow(onProgress, ask)
            if (askedBefore && tokenStore.current() == null) deleted = true
            if (deleted) DeletionResult.Deleted else result
        } finally {
            withContext(NonCancellable) { if (deleted) leave(after) else resumeBackup() }
        }
    }

    private suspend fun askNow(
        onProgress: (DeletionProgress) -> Unit,
        ask: suspend () -> AppResult<Unit>,
    ): DeletionResult = withContext(NonCancellable) {
        onProgress(DeletionProgress.Deleting)
        when (val answer = ask()) {
            is AppResult.Success -> DeletionResult.Deleted
            is AppResult.Failure -> DeletionResult.Failed(answer.error)
        }
    }

    override suspend fun finishInterrupted() = withContext(dispatchers.io) {
        val after = accountEnd.asked()
        // With a session the account may well be there: the next answer of the server tells.
        if (after != null && tokenStore.current() == null) leave(after)
    }

    private suspend fun leave(after: AfterDeletion) {
        tokenStore.clear()
        try {
            accountEnd.carryOut(after)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The account is gone either way. What is left to do here is done at the next start.
            ScanovaLog.error(TAG, "carry_out_failed", e)
        }
    }

    private fun resumeBackup() {
        if (tokenStore.current() == null) return
        syncScheduler.startPeriodicSync()
        syncScheduler.requestSync()
    }

    private companion object {
        const val TAG = "AccountDeletion"
    }
}

/**
 * The server said no, so the account is still there. Anything else (no answer, a server error)
 * leaves open what it did. [askedBefore]: that the session is not accepted may be what an
 * earlier try did.
 */
private fun AppError.isRefusal(askedBefore: Boolean): Boolean {
    if (this !is AppError.Api || httpStatus !in 400..499) return false
    return !askedBefore || code !in SESSION_ERRORS
}

private val SESSION_ERRORS =
    setOf(ApiErrorCode.UNAUTHENTICATED, ApiErrorCode.SESSION_REVOKED, ApiErrorCode.INVALID_REFRESH_TOKEN)
