package app.scanova.core.data.export

import java.text.Normalizer
import java.util.Locale

/** Longest name before a counter and an extension, in characters and in UTF-8 bytes. */
private const val MAX_CHARACTERS = 100

/** File systems stop at 255 bytes; this leaves room for " (1234).pdf". */
private const val MAX_BYTES = 200

/** Names Windows keeps for devices, also when an extension follows. */
private val RESERVED = Regex("^(?:con|prn|aux|nul|com[0-9¹²³]|lpt[0-9¹²³])(?:\\.|$)", RegexOption.IGNORE_CASE)

private const val REJECTED = "<>:\"/\\|?*"

/** Marks that make a name read differently from what it is (direction overrides), or that nobody sees. */
private val HIDDEN = setOf(0x200E, 0x200F, 0xFEFF) + (0x202A..0x202E) + (0x2066..0x2069)

/** [text] as the name of a file or folder on any computer. Never empty, never `.` or `..`. */
internal fun safeName(text: String, fallback: String): String {
    val cleaned = StringBuilder()
    Normalizer.normalize(text, Normalizer.Form.NFC).forEachCodePoint { codePoint ->
        val blank = isRejected(codePoint) || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
        when {
            !blank -> cleaned.appendCodePoint(codePoint)
            !cleaned.endsWith(' ') -> cleaned.append(' ')
        }
    }
    val name = trimmed(shortened(trimmed(cleaned.toString())))
    return when {
        name.isEmpty() -> fallback
        RESERVED.containsMatchIn(name) -> "_$name"
        else -> name
    }
}

/** What Windows, macOS, Linux or Android reject in a name, and half characters. */
private fun isRejected(codePoint: Int): Boolean = codePoint in HIDDEN ||
    (codePoint < Char.MAX_VALUE.code && codePoint.toChar() in REJECTED) ||
    when (Character.getType(codePoint).toByte()) {
        Character.CONTROL, Character.SURROGATE, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true
        else -> false
    }

/** Windows drops dots and spaces at the end; a dot at the start hides a file elsewhere. */
private fun trimmed(name: String): String = name.trim('.', ' ')

private fun shortened(name: String): String {
    val result = StringBuilder()
    var bytes = 0
    var characters = 0
    name.forEachCodePoint { codePoint ->
        bytes += utf8Length(codePoint)
        characters++
        // Both only grow: once over a limit, nothing is added any more.
        if (bytes <= MAX_BYTES && characters <= MAX_CHARACTERS) result.appendCodePoint(codePoint)
    }
    return result.toString()
}

private fun utf8Length(codePoint: Int): Int = when {
    codePoint < 0x80 -> 1
    codePoint < 0x800 -> 2
    codePoint < 0x10000 -> 3
    else -> 4
}

private inline fun String.forEachCodePoint(action: (Int) -> Unit) {
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        action(codePoint)
        index += Character.charCount(codePoint)
    }
}

/**
 * Hands out one path per document: `Folder/Title.pdf`, or `Title.pdf` for a document
 * without a folder. Two documents never get the same path, also not on file systems that
 * ignore upper and lower case: the second gets " (2)". The server builds the same archive
 * (`apps/api/src/export/archive-names.ts`); keep the two in step.
 *
 * @param taken names at the top level that the archive needs for itself
 */
internal class ArchiveNames(taken: List<String>) {
    private class Directory(val path: String) {
        val names = UniqueNames()
    }

    private val root = UniqueNames()
    private val folders = mutableMapOf<String, Directory>()

    init {
        taken.forEach { root.next(it, "") }
    }

    /** [folder] is empty for a document that is in none. */
    fun pdf(folder: String, title: String): String {
        val name = safeName(title, fallback = "Document")
        if (folder.isEmpty()) return root.next(name, ".pdf")
        val directory = folders.getOrPut(folder) { Directory(root.next(safeName(folder, fallback = "Folder"), "")) }
        return "${directory.path}/${directory.names.next(name, ".pdf")}"
    }
}

private class UniqueNames {
    private val taken = mutableSetOf<String>()

    fun next(base: String, extension: String): String {
        var candidate = base + extension
        var counter = 2
        while (!taken.add(candidate.lowercase(Locale.ROOT))) {
            candidate = "$base ($counter)$extension"
            counter++
        }
        return candidate
    }
}
