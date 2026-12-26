package app.scanova.android.entry

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import app.scanova.android.MainActivity
import app.scanova.feature.scan.session.CameraMode

/**
 * Something the app was asked to do from outside: the share menu, a home-screen
 * shortcut or the widget, the quick-settings tile or a reminder.
 */
sealed interface EntryRequest {
    /** Open the camera for [mode]. */
    data class Scan(val mode: CameraMode) : EntryRequest

    /** Import files the user will pick. */
    data object ChooseFiles : EntryRequest

    /** Files shared with Scanova, as content URIs. */
    data class ImportFiles(val uris: List<String>) : EntryRequest

    /** A reminder's notification was tapped. */
    data class OpenDocument(val documentId: String) : EntryRequest
}

/**
 * What crosses from [EntryActivity] to [MainActivity]. Both are reachable by any
 * app on the phone, so both ends check what they are given: the worst a stranger
 * can do is open the camera screen, offer a file, or name a document by its random id;
 * the user then sees it, after the app lock.
 */
internal object EntryIntents {
    const val ACTION_SCAN = "app.scanova.android.action.SCAN"
    const val ACTION_SCAN_ID_CARD = "app.scanova.android.action.SCAN_ID_CARD"
    const val ACTION_SCAN_BOOK = "app.scanova.android.action.SCAN_BOOK"
    const val ACTION_CHOOSE_FILES = "app.scanova.android.action.CHOOSE_FILES"
    private const val ACTION_IMPORT = "app.scanova.android.action.IMPORT"
    private const val ACTION_OPEN_DOCUMENT = "app.scanova.android.action.OPEN_DOCUMENT"
    private const val DOCUMENT_SCHEME = "scanova-document"

    /** Knocks on [EntryActivity] with [action], from a part of Scanova that has no window of its own. */
    fun entry(context: Context, action: String): Intent =
        Intent(context, EntryActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The files in a "share" sent by another app. */
    fun sharedFiles(context: Context, intent: Intent): List<Uri> {
        val streams = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterNotNull()
            else -> emptyList()
        }
        return streams.filter { isForeignContent(it.scheme, it.authority, context.packageName) }
    }

    /** Hands [action] to the running app, or starts it; whatever system picker lay on top of it is closed. */
    fun open(context: Context, action: String): Array<Intent> = afterStart(context, request(context, action))

    /** Like [open], passing on the permission to read [files]. */
    fun importFiles(context: Context, files: List<Uri>): Array<Intent> {
        val request = request(context, ACTION_IMPORT).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        request.clipData = ClipData.newRawUri(null, files.first()).also { clip ->
            files.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        }
        return afterStart(context, request)
    }

    /** Opens the app on one of its documents. */
    fun openDocument(context: Context, documentId: String): Array<Intent> =
        afterStart(context, request(context, ACTION_OPEN_DOCUMENT).setData(documentAddress(documentId)))

    private fun request(context: Context, action: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /**
     * An ordinary start, then [request]. Android keeps the first intent of a task and starts the
     * app with it again, from the recent apps or after an update. Were that the request itself,
     * the camera would open again, or the same files be imported twice.
     */
    private fun afterStart(context: Context, request: Intent): Array<Intent> {
        val start = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return arrayOf(start, request)
    }

    /** Names a document in an intent between Scanova's own parts. */
    fun documentAddress(documentId: String): Uri = Uri.fromParts(DOCUMENT_SCHEME, documentId, null)

    /** The document [address] names, or null when it is not an address of [documentAddress]. */
    fun documentId(address: Uri?): String? =
        address?.takeIf { it.scheme == DOCUMENT_SCHEME }?.schemeSpecificPart?.takeIf(::isDocumentId)

    /** A document's id is a UUID, written the usual way. */
    fun isDocumentId(text: String): Boolean = DOCUMENT_ID.matches(text)

    /** What [intent] asks of the app, or null when it is an ordinary start. */
    fun request(context: Context, intent: Intent?): EntryRequest? = when (intent?.action) {
        ACTION_SCAN -> EntryRequest.Scan(CameraMode.DOCUMENT)
        ACTION_SCAN_ID_CARD -> EntryRequest.Scan(CameraMode.ID_CARD)
        ACTION_SCAN_BOOK -> EntryRequest.Scan(CameraMode.BOOK)
        ACTION_CHOOSE_FILES -> EntryRequest.ChooseFiles
        ACTION_IMPORT -> {
            val clip = intent.clipData
            val files = (0 until (clip?.itemCount ?: 0))
                .mapNotNull { clip?.getItemAt(it)?.uri }
                .filter { isForeignContent(it.scheme, it.authority, context.packageName) }
            files.takeIf { it.isNotEmpty() }?.let { EntryRequest.ImportFiles(it.map(Uri::toString)) }
        }
        ACTION_OPEN_DOCUMENT -> documentId(intent.data)?.let { EntryRequest.OpenDocument(it) }
        else -> null
    }

    /**
     * Whether a file may be read on another app's request. Only files another app
     * offers through a content provider: a path, or one of Scanova's own files,
     * would make Scanova read its private storage for whoever asked.
     */
    fun isForeignContent(scheme: String?, authority: String?, ownPackage: String): Boolean {
        if (!scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) || authority.isNullOrEmpty()) return false
        // "10@authority" names the same provider for another user of the phone.
        val provider = authority.substringAfterLast('@')
        return provider != ownPackage && !provider.startsWith("$ownPackage.")
    }

    private val DOCUMENT_ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)
}
