package app.scanova.core.data.sync

import app.scanova.core.common.log.ScanovaLog
import app.scanova.core.common.result.AppError
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs the sync engine, one run at a time. The background worker and a
 * pull-to-refresh from the library both come through here, so they can never
 * upload the same document concurrently.
 */
class SyncRunner internal constructor(
    private val engine: SyncEngine,
    /** Called after a run that brought phone and server fully in line. */
    private val onComplete: () -> Unit = {},
    /** Called after every run, also one that stopped early: what it changed so far is here to stay. */
    private val afterRun: suspend () -> Unit = {},
) {
    private val mutex = Mutex()

    /** [restorePages]: also restore pages of documents from the server (see [SyncEngine.run]). */
    suspend fun run(restorePages: Boolean = true): SyncReport = mutex.withLock {
        val report = engine.run(restorePages)
        if (report.outcome == SyncOutcome.COMPLETE) onComplete()
        afterRun()
        ScanovaLog.info(TAG, "sync_finished outcome=${report.outcome}")
        report
    }

    /**
     * [SyncEngine.fetchEverything], and then [block] with what stopped it (null: everything is
     * here), before any other sync can change that again.
     */
    suspend fun <T> fetchEverything(onLeft: (Int) -> Unit, block: suspend (stoppedBy: AppError?) -> T): T = mutex.withLock {
        val stoppedBy = engine.fetchEverything(onLeft)
        afterRun()
        ScanovaLog.info(TAG, "fetch_finished complete=${stoppedBy == null}")
        block(stoppedBy)
    }

    /**
     * Runs [block] while no sync can run. Sign-out wipes the account's data this
     * way, so a sync already in progress cannot write that data back afterwards.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    private companion object {
        const val TAG = "Sync"
    }
}
