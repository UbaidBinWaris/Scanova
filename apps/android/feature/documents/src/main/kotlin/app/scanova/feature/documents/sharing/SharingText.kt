package app.scanova.feature.documents.sharing

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.scanova.core.data.sharing.FolderAccess
import app.scanova.core.data.sharing.FolderDocument
import app.scanova.core.data.sharing.LinkedDocument
import app.scanova.core.data.sharing.SharedFolder
import app.scanova.feature.documents.R
import app.scanova.feature.documents.common.formatDate
import java.time.Instant

/** "Lease", "Lease and Receipt", "Lease and 3 more". */
@Composable
internal fun linkTitle(documents: List<LinkedDocument>): String = when (documents.size) {
    0 -> stringResource(R.string.feature_documents_link_no_documents)
    1 -> documents[0].title
    2 -> stringResource(R.string.feature_documents_link_two, documents[0].title, documents[1].title)
    else -> {
        val others = documents.size - 1
        pluralStringResource(R.plurals.feature_documents_link_more, others, documents[0].title, others)
    }
}

/** "Your folder · 3 people · 4 documents". */
@Composable
internal fun folderDetails(folder: SharedFolder): String = stringResource(
    R.string.feature_documents_shared_folder_details,
    if (folder.access == FolderAccess.OWNER) {
        stringResource(R.string.feature_documents_shared_folder_yours)
    } else {
        stringResource(R.string.feature_documents_shared_folder_from, folder.ownerName)
    },
    peopleCount(folder.peopleCount),
    pluralStringResource(R.plurals.feature_documents_document_count, folder.documentCount, folder.documentCount),
)

/** What the person holding the phone may do in a folder: "Your folder", "From Sara · You can add documents". */
@Composable
internal fun ownAccess(access: FolderAccess, ownerName: String): String {
    val may = when (access) {
        FolderAccess.OWNER -> return stringResource(R.string.feature_documents_shared_folder_yours)
        FolderAccess.CONTRIBUTOR -> R.string.feature_documents_shared_folder_can_add
        FolderAccess.VIEWER -> R.string.feature_documents_shared_folder_can_look
    }
    return stringResource(
        R.string.feature_documents_two_facts,
        stringResource(R.string.feature_documents_shared_folder_from, ownerName),
        stringResource(may),
    )
}

@Composable
internal fun peopleCount(count: Int): String = pluralStringResource(R.plurals.feature_documents_people_count, count, count)

/** "3 pages · From Sara". */
@Composable
internal fun folderDocumentDetails(document: FolderDocument): String = stringResource(
    R.string.feature_documents_two_facts,
    pluralStringResource(R.plurals.feature_documents_page_count, document.pageCount, document.pageCount),
    if (document.isYours) {
        stringResource(R.string.feature_documents_shared_by_you)
    } else {
        stringResource(R.string.feature_documents_shared_folder_from, document.sharedBy)
    },
)

/** The day something ends. The server always says; a dash if it ever does not. */
internal fun endDate(instant: Instant?): String = instant?.let(::formatDate) ?: "–"

/** Hands an [address] to an app that sends it on. False when this phone has none. */
internal fun sendAddress(context: Context, address: String, subject: String, chooserTitle: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, address)
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    return try {
        context.startActivity(Intent.createChooser(send, chooserTitle))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
