package app.scanova.feature.documents.files

import app.scanova.core.data.documents.MAX_TITLE_LENGTH
import app.scanova.core.data.model.Document
import app.scanova.core.data.util.normalizeTags
import java.text.Collator
import java.util.Locale

// Changing several documents at once. The website plans the same changes (several.ts).

/** A tag of the picked documents, and whether every one of them has it. */
internal data class SharedTag(val tag: String, val onAll: Boolean)

/** The tags of several documents together, the ones they all have first. */
internal fun sharedTags(documents: List<Document>, locale: Locale = Locale.getDefault()): List<SharedTag> {
    val counts = LinkedHashMap<String, Pair<String, Int>>()
    documents.forEach { document ->
        normalizeTags(document.tags).distinctBy(::tagKey).forEach { tag ->
            val known = counts[tagKey(tag)]
            counts[tagKey(tag)] = (known?.first ?: tag) to (known?.second ?: 0) + 1
        }
    }
    val collator = Collator.getInstance(locale)
    return counts.values
        .map { (tag, count) -> SharedTag(tag, onAll = count == documents.size) }
        .sortedWith(compareByDescending<SharedTag> { it.onAll }.thenComparing(SharedTag::tag, collator::compare))
}

/** [add]: tags every document gets, unless it has them. [remove]: tags taken from every document that has them. */
internal data class TagChange(val add: List<String>, val remove: List<String>)

/** The new tags of each document that [change] touches; the others are left out. */
internal fun planTags(documents: List<Document>, change: TagChange): Map<String, List<String>> {
    val removed = change.remove.mapTo(HashSet(), ::tagKey)
    return documents.mapNotNull { document ->
        val tags = normalizeTags(document.tags.filter { tagKey(it) !in removed } + change.add).distinctBy(::tagKey)
        if (tags == document.tags) null else document.id to tags
    }.toMap()
}

internal enum class RenameMode {
    /** One name with a number behind it: "Lease 01", "Lease 02". */
    NUMBER,

    /** The same words in front of the titles they have. */
    PREFIX,
}

internal data class NewTitle(val id: String, val title: String, val before: String)

/**
 * New titles for several documents. Numbers count from the oldest scan; a single document
 * gets none. The titles always fit the title's length.
 */
internal fun planTitles(documents: List<Document>, mode: RenameMode, words: String): List<NewTitle> {
    val text = words.trim().replace(Regex("\\s+"), " ")
    if (text.isEmpty()) return emptyList()
    if (mode == RenameMode.PREFIX) {
        return documents.map { NewTitle(it.id, shorten("$text ${it.title}", MAX_TITLE_LENGTH), it.title) }
    }
    val digits = documents.size.toString().length
    return documents.sortedWith(compareBy<Document> { it.capturedAt }.thenBy { it.id }).mapIndexed { index, document ->
        val number = if (documents.size == 1) "" else " " + (index + 1).toString().padStart(digits, '0')
        NewTitle(document.id, shorten(text, MAX_TITLE_LENGTH - number.length) + number, document.title)
    }
}

/** Cuts without splitting a character that takes two code units, such as an emoji. */
private fun shorten(text: String, length: Int): String {
    if (text.length <= length) return text
    val cut = text.take(length)
    return (if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut).trimEnd()
}
