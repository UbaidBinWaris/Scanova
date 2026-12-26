package app.scanova.core.ml.insight

import java.time.LocalDate
import java.time.YearMonth

/** What happens on the day of a [ReminderHint]. */
enum class ReminderHintKind { DUE, EXPIRY }

/** A day written on a document that is worth a reminder. */
data class ReminderHint(val date: LocalDate, val kind: ReminderHintKind)

/**
 * Finds the day a bill is due or a card runs out in recognised text. It only ever offers:
 * the person confirms before anything is remembered, so it stays silent rather than guess.
 *
 * A date counts when the words before it say what it is ("Due Date: 20/11/2026", "Valid
 * from … to …"), or the heading above it does. Scanned tables put several headings above
 * several dates, or first all headings and then all dates; they are matched in order, and
 * only when there are as many of the one as of the other. Without that, a bill's or a card's
 * one remaining future date is taken: nothing else on them lies ahead.
 */
internal object ReminderFinder {
    /** A bill is not due years from now, and "31.12.2099" is no expiry date: both are misread or meant as "never". */
    private const val DUE_WITHIN_YEARS = 2L
    private const val EXPIRY_WITHIN_YEARS = 20L

    /** Words allowed between a label and its date: "Due date is Monday, 16 November". */
    private const val MAX_WORDS_BETWEEN = 4
    private const val MAX_HEADING_WORDS = 8

    private enum class Label { DUE, EXPIRY, VALID_FROM, OTHER, NONE }

    private class LabelledDate(val found: FoundDate, var label: Label?)

    private val PHRASES: Map<List<String>, Label> = buildMap {
        fun add(label: Label, vararg phrases: String) = phrases.forEach { put(MatchText.fold(it).split(' '), label) }
        add(
            Label.DUE,
            "due", "due date", "date due", "due on", "due by", "pay by", "pay before", "payable by", "payable before",
            "last date", "last date of payment", "last date for payment", "deadline",
        )
        add(
            Label.EXPIRY,
            "expiry", "expiry date", "date of expiry", "expires", "expires on", "expire", "exp", "exp date", "expiration",
            "expiration date", "date of expiration", "valid until", "valid till", "valid upto", "valid up to", "valid thru",
            "valid through", "valid to", "validity", "renewal", "renewal date", "renew by", "renew before",
        )
        add(Label.VALID_FROM, "valid from", "validity from", "effective from", "period of insurance from")
        add(
            Label.OTHER,
            "date", "birth", "date of birth", "dob", "born", "issue", "issued", "issued on", "date of issue", "issue date",
            "bill date", "invoice date", "statement date", "reading date", "order date", "delivery date", "from", "period",
            "month", "dated", "printed", "since", "joining date", "date of joining",
        )
        // "Due" that announces a reason, not a day.
        add(Label.NONE, "due to", "due diligence", "due respect")
    }
    private val LONGEST_PHRASE = PHRASES.keys.maxOf { it.size }
    private val RANGE_WORDS = setOf("", "to", "until", "till", "upto", "up to", "through", "thru").map(MatchText::fold).toSet()

    /** "06/2027" or "06/27", as cards print the month they run out. Only read where a label announces it. */
    private val NUMERIC_MONTH = Regex("(?<![\\d/.-])(0?[1-9]|1[0-2])\\s?[/-]\\s?(20\\d{2}|\\d{2})(?![\\d/.-])")

    fun find(type: DocumentType, text: String, today: LocalDate): ReminderHint? {
        val dates = labelledDates(text)
        val expiry = { labelled(dates, Label.EXPIRY, today)?.let { ReminderHint(it, ReminderHintKind.EXPIRY) } }
        val due = { labelled(dates, Label.DUE, today)?.let { ReminderHint(it, ReminderHintKind.DUE) } }
        return when (type) {
            // What was bought is paid for, and "EXP" on a prescription is the medicine's.
            DocumentType.RECEIPT, DocumentType.PRESCRIPTION -> null
            DocumentType.ID_CARD -> expiry() ?: remaining(dates, Label.EXPIRY, today)?.let { ReminderHint(it, ReminderHintKind.EXPIRY) }
            DocumentType.BILL -> due() ?: remaining(dates, Label.DUE, today)?.let { ReminderHint(it, ReminderHintKind.DUE) }
            DocumentType.BANK_STATEMENT -> due()
            else -> due() ?: expiry()
        }
    }

    private fun labelled(dates: List<LabelledDate>, label: Label, today: LocalDate): LocalDate? =
        dates.filter { it.label == label }.firstNotNullOfOrNull { it.found.dayFor(label, today) }

    /** The one future date without a label, while no date has the [wanted] one, not even a past date. */
    private fun remaining(dates: List<LabelledDate>, wanted: Label, today: LocalDate): LocalDate? {
        if (dates.any { it.label == wanted }) return null
        return dates.filter { it.label == null && it.found.date != null }
            .mapNotNull { it.found.dayFor(wanted, today) }
            .distinct()
            .singleOrNull { it > today }
    }

    private fun FoundDate.dayFor(label: Label, today: LocalDate): LocalDate? {
        // Valid until a month means until its last day; a bill is due on a day.
        val day = date ?: month.atEndOfMonth().takeIf { label == Label.EXPIRY } ?: return null
        val latest = today.plusYears(if (label == Label.DUE) DUE_WITHIN_YEARS else EXPIRY_WITHIN_YEARS)
        return day.takeIf { it in today..latest }
    }

    private fun labelledDates(text: String): List<LabelledDate> {
        val lines = text.lines()
        val found = DateFinder.find(text).groupBy { it.line }
        val byLine = lines.indices.associateWith { index ->
            labelsBefore(lines[index], (found[index].orEmpty() + numericMonths(lines[index], index)).sortedBy { it.range.first })
        }
        labelFromHeadings(lines, byLine)
        return lines.indices.flatMap { byLine.getValue(it) }
    }

    /** Gives every date of a line the label written between it and the date before it. */
    private fun labelsBefore(line: String, dates: List<FoundDate>): List<LabelledDate> {
        var from = 0
        var previous: Label? = null
        return dates.map { date ->
            val between = line.substring(from.coerceAtMost(date.range.first), date.range.first)
            from = date.range.last + 1
            val label = labelAtEnd(between) ?: endOfRange(previous).takeIf { MatchText.fold(between) in RANGE_WORDS }
            previous = label
            LabelledDate(date, label)
        }
    }

    /** What the second date of "from … to …" is, given the label of the first. */
    private fun endOfRange(start: Label?): Label? = when (start) {
        Label.VALID_FROM -> Label.EXPIRY
        // The end of a billing period is not the day the bill is due.
        Label.OTHER -> Label.OTHER
        else -> null
    }

    /** Dates that stand alone take the labels of the headings right above them, one by one. */
    private fun labelFromHeadings(lines: List<String>, byLine: Map<Int, List<LabelledDate>>) {
        val filled = lines.indices.filter { lines[it].isNotBlank() }
        var at = 0
        while (at < filled.size) {
            val block = filled.drop(at).takeWhile { line -> byLine.getValue(line).let { it.isNotEmpty() && it.all { date -> date.label == null } } }
            if (block.isEmpty()) {
                at++
                continue
            }
            val headings = filled.take(at)
                .takeLastWhile { line -> byLine.getValue(line).isEmpty() && isHeading(lines[line]) }
                .flatMap { labelsIn(lines[it]) }
            val dates = block.flatMap { byLine.getValue(it) }
            if (headings.size == dates.size) dates.zip(headings).forEach { (date, label) -> date.label = label }
            at += block.size
        }
    }

    private fun isHeading(line: String): Boolean =
        line.none(Char::isDigit) && line.trim().split(Regex("\\s+")).size <= MAX_HEADING_WORDS && labelsIn(line).isNotEmpty()

    private fun numericMonths(line: String, index: Int): List<FoundDate> {
        val digits = DateFinder.fixDigits(line)
        return NUMERIC_MONTH.findAll(digits)
            .filter { labelAtEnd(line.substring(0, it.range.first)) == Label.EXPIRY }
            .map { match ->
                val year = match.groupValues[2].toInt().let { if (it < 100) 2000 + it else it }
                FoundDate(null, YearMonth.of(year, match.groupValues[1].toInt()), index, DateRole.OTHER_DATE, match.range)
            }
            .toList()
    }

    /** The label [text] ends with, give or take a few words. */
    private fun labelAtEnd(text: String): Label? {
        val words = words(text)
        var last: Label? = null
        var end = 0
        scan(words) { label, _, to ->
            last = label
            end = to
        }
        return last?.takeIf { it != Label.NONE && words.size - end <= MAX_WORDS_BETWEEN }
    }

    private fun labelsIn(text: String): List<Label> = buildList {
        scan(words(text)) { label, _, _ -> if (label != Label.NONE) add(label) }
    }

    private fun words(text: String): List<String> = MatchText.fold(text).split(' ').filter { it.isNotEmpty() }

    /** Reports every label in [words] from left to right, always the longest phrase that fits. */
    private inline fun scan(words: List<String>, report: (label: Label, from: Int, to: Int) -> Unit) {
        var at = 0
        while (at < words.size) {
            val size = (minOf(LONGEST_PHRASE, words.size - at) downTo 1).firstOrNull { words.subList(at, at + it) in PHRASES }
            if (size == null) {
                at++
            } else {
                report(PHRASES.getValue(words.subList(at, at + size)), at, at + size)
                at += size
            }
        }
    }
}
