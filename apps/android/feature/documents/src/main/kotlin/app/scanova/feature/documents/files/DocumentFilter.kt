package app.scanova.feature.documents.files

import app.scanova.core.data.model.Document
import app.scanova.core.ml.insight.DocumentType
import java.text.Collator
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** When a document was scanned, as the filter offers it. The website offers the same. */
internal enum class ScanPeriod { ANY, WEEK, MONTH, THIS_YEAR, LAST_YEAR, DATES }

/** What the list is narrowed down to, within the part of the library on screen. */
internal data class DocumentFilter(
    /** A type or a tag of the user's own; null: any. A recognised type is a tag too. */
    val tag: String? = null,
    val scanned: ScanPeriod = ScanPeriod.ANY,
    /** The first and the last day of [ScanPeriod.DATES]; either may be left open. */
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    val isActive: Boolean get() = tag != null || scanned != ScanPeriod.ANY

    /** Another period; the chosen days belong to [ScanPeriod.DATES] only. */
    fun scanned(period: ScanPeriod): DocumentFilter = copy(scanned = period, from = null, to = null)

    /** The first and the last day it lets through; null: no limit. */
    fun days(today: LocalDate): Pair<LocalDate?, LocalDate?> = when (scanned) {
        ScanPeriod.ANY -> null to null
        ScanPeriod.WEEK -> today.minusDays(6) to null
        ScanPeriod.MONTH -> today.minusDays(29) to null
        ScanPeriod.THIS_YEAR -> LocalDate.of(today.year, 1, 1) to null
        ScanPeriod.LAST_YEAR -> LocalDate.of(today.year - 1, 1, 1) to LocalDate.of(today.year - 1, 12, 31)
        // Chosen the wrong way round, the two days still mean the time between them.
        ScanPeriod.DATES -> if (from != null && to != null && from > to) to to from else from to to
    }

    /** As text, to survive the app being closed in the background. */
    fun save(): List<String> = listOf(tag.orEmpty(), scanned.name, from?.toString().orEmpty(), to?.toString().orEmpty())

    companion object {
        fun restore(saved: List<String>?): DocumentFilter {
            if (saved?.size != 4) return DocumentFilter()
            val (tag, scanned, from, to) = saved
            return DocumentFilter(
                tag = tag.ifEmpty { null },
                scanned = ScanPeriod.entries.firstOrNull { it.name == scanned } ?: ScanPeriod.ANY,
                from = from.ifEmpty { null }?.let(LocalDate::parse),
                to = to.ifEmpty { null }?.let(LocalDate::parse),
            )
        }
    }
}

internal fun filterDocuments(
    documents: List<Document>,
    filter: DocumentFilter,
    today: LocalDate,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Document> {
    if (!filter.isActive) return documents
    val (first, last) = filter.days(today)
    val tag = filter.tag?.let(::tagKey)
    return documents.filter { document ->
        val day = document.capturedAt.atZone(zone).toLocalDate()
        (tag == null || document.tags.any { tagKey(it) == tag }) &&
            (first == null || day >= first) &&
            (last == null || day <= last)
    }
}

/** What makes two spellings the same tag. */
internal fun tagKey(tag: String): String = Normalizer.normalize(tag.trim(), Normalizer.Form.NFC).lowercase(Locale.ENGLISH)

/** The tags in use, to choose from. */
internal data class TagsInUse(
    /** The recognised types, in their fixed order. */
    val types: List<DocumentType> = emptyList(),
    /** The user's own tags, A to Z. */
    val own: List<String> = emptyList(),
)

internal fun tagsInUse(documents: List<Document>, locale: Locale = Locale.getDefault()): TagsInUse {
    val used = LinkedHashMap<String, String>()
    documents.forEach { document -> document.tags.forEach { used.putIfAbsent(tagKey(it), it) } }
    val types = DocumentType.entries.filter { type -> type.tag?.let { used.remove(tagKey(it)) } != null }
    return TagsInUse(types, used.values.sortedWith(Collator.getInstance(locale)))
}
