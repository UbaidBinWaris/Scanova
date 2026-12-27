package app.scanova.feature.documents.sharing

import app.scanova.core.data.model.Document
import app.scanova.core.data.model.SyncState

/** Whether documents can be shared already: other people only see what is on the server. */
internal sealed interface ShareReadiness {
    data object Ready : ShareReadiness

    /** The backup is on its way: [done] of [total] are there. */
    data class Waiting(val done: Int, val total: Int) : ShareReadiness

    /** The server refused this one; waiting does not help. */
    data class Refused(val document: Document) : ShareReadiness

    /** None of them is in the library any more. */
    data object Gone : ShareReadiness
}

/** On the server, exactly as it is on this phone. */
internal val Document.isBackedUp: Boolean get() = syncState == SyncState.SYNCED && !hasUnsyncedChanges

/** Where the documents called [ids] stand, given everything in the [library]. */
internal fun shareReadiness(ids: Collection<String>, library: List<Document>): ShareReadiness {
    val wanted = ids.toSet()
    val chosen = library.filter { it.id in wanted }
    val refused = chosen.firstOrNull { it.syncState == SyncState.FAILED }
    val done = chosen.count { it.isBackedUp }
    return when {
        chosen.isEmpty() -> ShareReadiness.Gone
        refused != null -> ShareReadiness.Refused(refused)
        done < chosen.size -> ShareReadiness.Waiting(done, chosen.size)
        else -> ShareReadiness.Ready
    }
}
