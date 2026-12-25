package app.scanova.feature.tools.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle

/**
 * Puts [text] on the clipboard, marked sensitive so Android does not show it in
 * the copy preview or keyboard suggestions. Returns false when it could not be
 * copied (e.g. far too long for the clipboard).
 */
internal fun copyToClipboard(context: Context, label: String, text: String): Boolean {
    if (text.isEmpty()) return false
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = ClipData.newPlainText(label, text).apply {
        description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    }
    return try {
        clipboard.setPrimaryClip(clip)
        true
    } catch (e: RuntimeException) {
        false
    }
}

/** `ClipDescription.EXTRA_IS_SENSITIVE` (API 33), honoured by many older keyboards and clipboard tools too. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
