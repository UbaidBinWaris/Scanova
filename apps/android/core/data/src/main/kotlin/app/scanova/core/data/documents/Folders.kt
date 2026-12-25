package app.scanova.core.data.documents

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** Longest folder name, as in the API contract. */
const val MAX_FOLDER_LENGTH = 80

/** Documents stay in the trash this long before they are deleted for good; the server uses the same time. */
const val TRASH_RETENTION_DAYS = 30L

/** What the user typed as a folder name, ready to store: one line, no space around it. Empty means "no folder". */
fun cleanFolderName(name: String): String =
    name.replace(Regex("\\s+"), " ").trim().take(MAX_FOLDER_LENGTH).trim()

/** "Taxes" and "taxes" are one folder: people type names by hand, on several devices. */
fun isSameFolder(a: String, b: String): Boolean = folderKey(a) == folderKey(b)

/** The distinct folders among [names], A to Z, each in the first spelling met. */
fun distinctFolders(names: Iterable<String>, locale: Locale = Locale.getDefault()): List<String> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    return names.filter { it.isNotEmpty() }.sorted().distinctBy(::folderKey).sortedWith(collator)
}

private fun folderKey(name: String): String =
    Normalizer.normalize(name.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)
