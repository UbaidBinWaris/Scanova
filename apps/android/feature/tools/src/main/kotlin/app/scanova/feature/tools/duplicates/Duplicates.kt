package app.scanova.feature.tools.duplicates

import app.scanova.core.data.model.Document

/** What makes documents of a group the same, from certain to likely. */
internal enum class SameBy {
    /** The very same pages, such as one file imported twice. */
    PAGES,

    /** The same text, such as one paper scanned twice. */
    TEXT,

    /** Little text, but the pages look the same. */
    PICTURE,
}

/** Documents that are the same, the one to keep first. */
internal data class DuplicateGroup(val documents: List<Document>, val by: SameBy) {
    /**
     * The copies that can go without a look. Only when the pages are the very same: of two
     * papers with the same text, one may be signed.
     */
    val spare: List<Document> get() = if (by == SameBy.PAGES) documents.drop(1) else emptyList()
}

internal object Duplicates {

    /** The one with the most of the user's work on it first, then the longest, then the oldest. */
    private val bestFirst = compareByDescending<Document>(::work).thenByDescending { it.pageCount }.thenBy { it.capturedAt }.thenBy { it.id }

    /**
     * Puts the documents that are the same together. Every document of a group is the same as
     * each of the others: otherwise a chain of small differences would join quite different ones.
     *
     * @param same tells what makes two documents the same, or null when they are not
     */
    suspend fun groups(documents: List<Document>, same: suspend (Document, Document) -> SameBy?): List<DuplicateGroup> {
        val groups = ArrayList<Pair<MutableList<Document>, SameBy>>()
        for (document in documents.sortedWith(bestFirst)) {
            val joined = groups.indices.firstNotNullOfOrNull { index ->
                val (members, by) = groups[index]
                weakest(members, by, document, same)?.let { index to it }
            }
            if (joined == null) {
                groups += mutableListOf(document) to SameBy.PAGES
            } else {
                val (index, by) = joined
                groups[index] = groups[index].first.apply { add(document) } to by
            }
        }
        return groups.filter { it.first.size > 1 }
            .map { (members, by) -> DuplicateGroup(members, by) }
            .sortedWith(compareBy<DuplicateGroup> { it.by }.thenByDescending { group -> group.documents.maxOf { it.capturedAt } })
    }

    /** What makes [document] the same as all [members], or null when it differs from one of them. */
    private suspend fun weakest(members: List<Document>, by: SameBy, document: Document, same: suspend (Document, Document) -> SameBy?): SameBy? {
        var weakest = by
        for (member in members) weakest = maxOf(weakest, same(member, document) ?: return null)
        return weakest
    }

    private fun work(document: Document): Int = listOf(
        document.favorite,
        document.reminder != null,
        document.note.isNotEmpty(),
        document.folder.isNotEmpty(),
        document.tags.isNotEmpty(),
    ).count { it }
}
