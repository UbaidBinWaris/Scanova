package app.scanova.feature.tools.text

/**
 * One stretch of text read in one go, about a sentence: [spoken] is said while
 * the characters [start] until [end] of section [section] are marked.
 */
internal data class SpeechPart(val section: Int, val start: Int, val end: Int, val spoken: String)

/**
 * Cuts recognised text into parts to read aloud. Recognised text ends its lines
 * where the paper does, so lines that belong to one sentence are joined first;
 * headings, addresses and table rows stay parts of their own, which the voice
 * separates with a pause.
 */
internal fun speechParts(sections: List<String>): List<SpeechPart> = sections.flatMapIndexed { index, text ->
    paragraphs(text)
        .flatMap { sentences(text, it) }
        .flatMap { shortened(text, it) }
        .map { range -> SpeechPart(index, range.first, range.last + 1, spoken(text.substring(range))) }
        .filter { part -> part.spoken.any(Char::isLetterOrDigit) }
}

/** The stretches of [text] made of lines that run on into each other. */
private fun paragraphs(text: String): List<IntRange> {
    val lines = buildList {
        var start = 0
        while (start <= text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            add(start until end)
            start = end + 1
        }
    }
    val longest = lines.maxOf { it.count() }
    val result = mutableListOf<IntRange>()
    var open: IntRange? = null
    lines.forEach { line ->
        val current = open
        val words = text.substring(line)
        open = when {
            words.isBlank() -> {
                current?.let(result::add)
                null
            }
            current == null -> line
            runsOn(text.substring(current), lastLine = text.substring(current).substringAfterLast('\n'), next = words, longest) ->
                current.first..line.last
            else -> {
                result += current
                line
            }
        }
    }
    open?.let(result::add)
    return result
}

/** Whether the sentence in [soFar] goes on in [next]: the line was full, or [next] cannot start a sentence. */
private fun runsOn(soFar: String, lastLine: String, next: String, longest: Int): Boolean {
    val first = next.trimStart().first()
    val ended = soFar.trimEnd().last() in ".!?:"
    return when {
        first.isLowerCase() -> true
        ended -> false
        else -> lastLine.length >= maxOf(FULL_LINE_MIN, (longest * FULL_LINE).toInt())
    }
}

private fun sentences(text: String, paragraph: IntRange): List<IntRange> {
    val result = mutableListOf<IntRange>()
    var start = paragraph.first
    SentenceEnd.findAll(text.substring(paragraph)).forEach { match ->
        val end = paragraph.first + match.range.last
        if (!isAbbreviated(text.substring(start, paragraph.first + match.range.first))) {
            result += start..end
            start = end + 1
        }
    }
    if (start <= paragraph.last) result += start..paragraph.last
    return result.map { trimmed(text, it) }.filterNot(IntRange::isEmpty)
}

/** Whether the stop after [before] belongs to its last word: "3. Payment", "Dr. Smith", "J. Smith", "No. 7". */
private fun isAbbreviated(before: String): Boolean {
    val words = before.trim().split(Regex("\\s+"))
    val last = words.last().trimStart('(', '[')
    val isNumbering = words.size == 1 && last.length <= 3 && last.all(Char::isLetterOrDigit)
    return isNumbering || (last.length == 1 && last[0].isLetter()) || last.lowercase() in Abbreviations
}

/** Speech engines refuse very long texts; cuts at spaces. */
private fun shortened(text: String, range: IntRange): List<IntRange> {
    val result = mutableListOf<IntRange>()
    var start = range.first
    while (range.last - start >= MAX_SPOKEN) {
        val space = text.substring(start, start + MAX_SPOKEN).indexOfLast(Char::isWhitespace)
        val end = if (space > 0) start + space - 1 else start + MAX_SPOKEN - 1
        result += trimmed(text, start..end)
        start = end + 1
    }
    result += trimmed(text, start..range.last)
    return result.filterNot(IntRange::isEmpty)
}

private fun trimmed(text: String, range: IntRange): IntRange {
    var first = range.first
    var last = range.last
    while (first <= last && text[first].isWhitespace()) first++
    while (last >= first && text[last].isWhitespace()) last--
    return first..last
}

/** A word divided over two lines is one word again, and a line break is a space. */
private fun spoken(text: String): String =
    text.replace(DividedWord, "").replace(Regex("\\s+"), " ").trim()

/** A full stop, question or exclamation mark (and closing quotes) before a new sentence; not inside "3.50" or "e.g. this". */
private val SentenceEnd = Regex("""[.!?]+["'”’)\]]*(?=\s+["'“‘(\[]*[\p{Lu}])""")
private val DividedWord = Regex("""(?<=\p{L})-\s*\n\s*(?=\p{Ll})""")

private val Abbreviations = setOf("mr", "mrs", "ms", "dr", "prof", "st", "no", "nos", "art", "sec", "vs", "fig", "tel")

/** A line this much of the longest one was ended by the edge of the paper, not by the writer. */
private const val FULL_LINE = 0.75

/** Shorter lines are never full: addresses and lists have only short ones. */
private const val FULL_LINE_MIN = 30
private const val MAX_SPOKEN = 1_000
