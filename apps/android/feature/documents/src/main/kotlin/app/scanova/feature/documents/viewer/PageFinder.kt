package app.scanova.feature.documents.viewer

import app.scanova.core.ml.text.PlacedWord
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow

/** Part of a page, as fractions (0..1) of its width and height. */
internal data class PageBox(val left: Float, val top: Float, val width: Float, val height: Float) {
    val centerX: Float get() = left + width / 2
    val centerY: Float get() = top + height / 2
}

/** One place on a page (zero-based) where the searched words are: a box around each word or part of one. */
internal data class FoundPlace(val page: Int, val boxes: List<PageBox>)

/** What is known so far about a search, in page order. */
internal data class FindProgress(
    val places: List<FoundPlace>,
    /** How many pages have been looked at; the rest is still to come unless [done]. */
    val pagesRead: Int,
    val done: Boolean,
    /** False when no page looked at so far has any text at all. */
    val anyText: Boolean,
)

/**
 * Finds words on the pages of the open document. The phone keeps a page's text but not
 * where its words are, so [readWords] reads the page again; once per page, and only
 * pages that can have a match.
 *
 * @param knownTexts the stored text of each page; blank or missing when none is known yet.
 */
internal class PageFinder(
    private val pageCount: Int,
    private val knownTexts: List<String>,
    private val readWords: suspend (page: Int) -> List<PlacedWord>,
) {
    private val pages = HashMap<Int, SearchablePage>()
    private val foldedTexts = HashMap<Int, String>()

    /**
     * Looks for [query] on every page, beginning with page [from], and reports after each.
     * Capitals and accents do not matter. When the words are nowhere next to each other,
     * each is looked for on its own, as the search over all documents does.
     */
    fun find(query: String, from: Int): Flow<FindProgress> = flow {
        val phrase = foldForFind(query)
        if (phrase.isEmpty()) return@flow
        val words = phrase.split(' ').distinct()
        val together = look(listOf(phrase), from, last = words.size == 1)
        if (words.size > 1) {
            if (together.places.isEmpty()) look(words, from, last = true) else emit(together.copy(done = true))
        }
    }

    private suspend fun FlowCollector<FindProgress>.look(needles: List<String>, from: Int, last: Boolean): FindProgress {
        val found = sortedMapOf<Int, List<FoundPlace>>()
        var progress = FindProgress(emptyList(), pagesRead = 0, done = last && pageCount == 0, anyText = false)
        if (pageCount == 0) emit(progress)
        val start = from.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        ((start until pageCount) + (0 until start)).forEachIndexed { index, page ->
            if (canHave(page, needles)) {
                found[page] = pageAt(page).find(needles).map { boxes -> FoundPlace(page, boxes) }
            }
            progress = FindProgress(
                places = found.values.flatten(),
                pagesRead = index + 1,
                done = last && index == pageCount - 1,
                anyText = progress.anyText || knownText(page).isNotEmpty() || pages[page]?.text?.isNotBlank() == true,
            )
            emit(progress)
        }
        return progress
    }

    private fun canHave(page: Int, needles: List<String>): Boolean {
        val text = knownText(page)
        return text.isEmpty() || needles.any { it in text }
    }

    private fun knownText(page: Int): String =
        foldedTexts.getOrPut(page) { foldForFind(knownTexts.getOrNull(page).orEmpty()) }

    private suspend fun pageAt(page: Int): SearchablePage =
        pages[page] ?: SearchablePage(readWords(page)).also { pages[page] = it }
}

/** A page's words as one folded text, and which word each of its characters came from. */
internal class SearchablePage(private val words: List<PlacedWord>) {
    val text: String
    private val wordAt: IntArray
    private val offsetAt: IntArray

    init {
        val joined = StringBuilder()
        val wordOf = ArrayList<Int>()
        val offsetOf = ArrayList<Int>()
        words.forEachIndexed { index, word ->
            word.text.forEachIndexed { offset, char ->
                foldChar(char).forEach { folded ->
                    joined.append(folded)
                    wordOf += index
                    offsetOf += offset
                }
            }
            joined.append(' ')
            wordOf += NO_WORD
            offsetOf += 0
        }
        text = joined.toString()
        wordAt = wordOf.toIntArray()
        offsetAt = offsetOf.toIntArray()
    }

    /** Every place where one of [needles] (folded) is, in reading order, as boxes around the words. */
    fun find(needles: List<String>): List<List<PageBox>> {
        val spans = needles.flatMap(::occurrences).sortedWith(compareBy({ it.first }, { -it.last }))
        var end = -1
        return spans.mapNotNull { span ->
            // "in" inside "invoice" when both were searched for: one place, not two.
            if (span.first <= end) return@mapNotNull null
            end = span.last
            boxesOf(span)
        }
    }

    private fun occurrences(needle: String): List<IntRange> = buildList {
        var at = text.indexOf(needle)
        while (at >= 0) {
            add(at until at + needle.length)
            at = text.indexOf(needle, at + needle.length)
        }
    }

    /** The part of each word that is covered, taking its letters as equally wide. */
    private fun boxesOf(span: IntRange): List<PageBox> =
        span.filter { wordAt[it] != NO_WORD }.groupBy { wordAt[it] }.map { (index, characters) ->
            val word = words[index]
            val letter = word.width / word.text.length
            val from = offsetAt[characters.first()]
            val to = offsetAt[characters.last()] + 1
            PageBox(word.left + letter * from, word.top, letter * (to - from), word.height)
        }

    private companion object {
        const val NO_WORD = -1
    }
}

/** Text as it is compared: no capitals, no accents, plain quotes and dashes, single spaces. */
internal fun foldForFind(text: String): String =
    buildString { text.forEach { append(foldChar(it)) } }.replace(SPACES, " ").trim()

private fun foldChar(char: Char): String = when {
    char.isWhitespace() -> " "
    char == '‘' || char == '’' -> "'"
    char == '“' || char == '”' -> "\""
    char == '‐' || char == '‑' || char == '–' || char == '—' -> "-"
    char == SOFT_HYPHEN -> ""
    // Plain letters and digits, which nearly all are, need nothing taken apart.
    char.code < FIRST_NON_ASCII -> char.lowercase()
    // Takes accents off their letters and ligatures apart: "ﬁ" becomes "fi".
    else -> Normalizer.normalize(char.toString(), Normalizer.Form.NFKD).replace(ACCENTS, "").lowercase(Locale.ROOT)
}

private val SPACES = Regex(" +")
private val ACCENTS = Regex("\\p{M}+")
private const val SOFT_HYPHEN = '\u00AD'
private const val FIRST_NON_ASCII = 128
