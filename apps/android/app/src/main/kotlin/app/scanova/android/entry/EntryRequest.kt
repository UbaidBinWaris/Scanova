package app.scanova.android.entry

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import app.scanova.android.MainActivity

/** Something the app was asked to do from outside: the share menu, a home-screen shortcut or the quick-settings tile. */
sealed interface EntryRequest {
    data object Scan : EntryRequest

    data object ScanIdCard : EntryRequest

    /** Import files the user will pick. */
    data object ChooseFiles : EntryRequest

    /** Files shared with Scanova, as content URIs. */
    data class ImportFiles(val uris: List<String>) : EntryRequest
}

/**
 * What crosses from [EntryActivity] to [MainActivity]. Both are reachable by any
 * app on the phone, so both ends check what they are given: the worst a stranger
 * can do is open the camera screen or offer a file, which the user then sees.
 */
internal object EntryIntents {
    const val ACTION_SCAN = "app.scanova.android.action.SCAN"
    const val ACTION_SCAN_ID_CARD = "app.scanova.android.action.SCAN_ID_CARD"
    const val ACTION_CHOOSE_FILES = "app.scanova.android.action.CHOOSE_FILES"
    private const val ACTION_IMPORT = "app.scanova.android.action.IMPORT"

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
    fun open(context: Context, action: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(action)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Like [open], passing on the permission to read [files]. */
    fun importFiles(context: Context, files: List<Uri>): Intent = open(context, ACTION_IMPORT).apply {
        clipData = ClipData.newRawUri(null, files.first()).also { clip ->
            files.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** What [intent] asks of the app, or null when it is an ordinary start. */
    fun request(context: Context, intent: Intent?): EntryRequest? = when (intent?.action) {
        ACTION_SCAN -> EntryRequest.Scan
        ACTION_SCAN_ID_CARD -> EntryRequest.ScanIdCard
        ACTION_CHOOSE_FILES -> EntryRequest.ChooseFiles
        ACTION_IMPORT -> {
            val clip = intent.clipData
            val files = (0 until (clip?.itemCount ?: 0))
                .mapNotNull { clip?.getItemAt(it)?.uri }
                .filter { isForeignContent(it.scheme, it.authority, context.packageName) }
            files.takeIf { it.isNotEmpty() }?.let { EntryRequest.ImportFiles(it.map(Uri::toString)) }
        }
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
}
