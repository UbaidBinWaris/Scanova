package app.scanova.feature.tools.receipts

import app.scanova.core.data.export.ReceiptLine
import app.scanova.core.ml.insight.PlacedReceipt
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Currency
import java.util.Locale

/** A document picked for the spreadsheet. */
internal data class PickedDocument(val id: String, val title: String, val pageCount: Int)

/** One receipt on its way into the spreadsheet: what the phone read, corrected by the person where it was wrong. */
internal data class ReceiptEntry(
    val documentId: String,
    val documentTitle: String,
    /** Where in the document it starts, zero-based. */
    val page: Int,
    val shop: String,
    val date: LocalDate?,
    /** The total as it is typed. */
    val amount: String,
    /** ISO code, or what was typed of it; may be empty. */
    val currency: String,
) {
    /** A document can hold several receipts. */
    val id: String get() = "$documentId/$page"

    val total: BigDecimal? get() = Amounts.parse(amount, currency)

    /** Nothing is left to fill in. */
    val isComplete: Boolean get() = shop.isNotBlank() && date != null && total != null && currency.isNotBlank()
}

/** Amounts as people type them, in any country's way. */
internal object Amounts {
    private val SPACES = Regex("[\\s'’]")
    private val PLAIN = Regex("^-?\\d{1,10}([.,]\\d+)*$")

    /**
     * "1850", "1,234.50", "1.234,50" and "1 234,5" as a number; null when it is not one.
     * A last group of three digits is thousands, except where money has three decimals (Kuwait).
     */
    fun parse(text: String, currency: String = ""): BigDecimal? {
        val clean = text.replace(SPACES, "")
        if (!PLAIN.matches(clean)) return null
        val mark = clean.indexOfLast { it == '.' || it == ',' }
        if (mark < 0) return BigDecimal(clean)
        val after = clean.length - mark - 1
        val repeated = clean.count { it == clean[mark] } > 1
        // "0.500" is half of one, not five hundred.
        val thousands = repeated || (after == 3 && decimals(currency) != 3 && clean.substring(0, mark).trimStart('-') != "0")
        if (thousands && after != 3) return null
        val whole = (if (thousands) clean else clean.substring(0, mark)).filter { it.isDigit() || it == '-' }
        return BigDecimal(if (thousands) whole else "$whole.${clean.substring(mark + 1)}").takeIf { it.scale() <= MAX_DECIMALS }
    }

    /** A total as the field shows it: digits and a point, with the decimals it was read with. */
    fun text(total: BigDecimal): String = total.toPlainString()

    private fun decimals(currency: String): Int = currencyOf(currency)?.defaultFractionDigits ?: 2

    private const val MAX_DECIMALS = 3
}

internal fun currencyOf(code: String): Currency? = try {
    Currency.getInstance(code)
} catch (e: IllegalArgumentException) {
    null
}

/** The currency of the phone's own country ("PKR"), or null when it has none set. */
internal fun homeCurrency(locale: Locale = Locale.getDefault()): String? = try {
    Currency.getInstance(locale)?.currencyCode
} catch (e: IllegalArgumentException) {
    null
}

/** The rules between reading receipts and writing the spreadsheet. */
internal object ReceiptEntries {
    fun of(document: PickedDocument, receipts: List<PlacedReceipt>): List<ReceiptEntry> = receipts.map { (page, details) ->
        ReceiptEntry(
            documentId = document.id,
            documentTitle = document.title,
            page = page,
            shop = details.shop.orEmpty(),
            date = details.date,
            amount = details.total?.let(Amounts::text).orEmpty(),
            currency = details.currency.orEmpty(),
        )
    }

    /**
     * [entries] as they are shown first: a receipt that does not name its currency gets the one most
     * others are in, or else [home]; those with something missing come first, then the oldest.
     */
    fun arranged(entries: List<ReceiptEntry>, home: String?): List<ReceiptEntry> {
        val usual = entries.filter { it.currency.isNotEmpty() }.groupingBy { it.currency }.eachCount().maxByOrNull { it.value }?.key ?: home.orEmpty()
        return entries
            .map { if (it.currency.isEmpty()) it.copy(currency = usual) else it }
            .sortedWith(compareBy<ReceiptEntry> { it.isComplete }.thenBy(nullsFirst()) { it.date })
    }

    /** The lines of the spreadsheet, oldest first; receipts without a date at the end. */
    fun lines(entries: List<ReceiptEntry>, pageOf: (title: String, page: Int) -> String): List<ReceiptLine> = entries
        .sortedWith(compareBy(nullsLast()) { it.date })
        .map {
            ReceiptLine(
                date = it.date,
                shop = it.shop.trim(),
                total = it.total,
                currency = it.currency.trim(),
                document = if (it.page == 0) it.documentTitle else pageOf(it.documentTitle, it.page + 1),
            )
        }

    // ── Kept while Android ends the app in the background ───────────────

    fun save(entries: List<ReceiptEntry>): ArrayList<String> = entries.mapTo(ArrayList()) {
        listOf(it.documentId, it.documentTitle, it.page, it.shop, it.date ?: "", it.amount, it.currency).joinToString(SEPARATOR)
    }

    fun restore(saved: List<String>): List<ReceiptEntry> = saved.mapNotNull { line ->
        val parts = line.split(SEPARATOR).takeIf { it.size == 7 } ?: return@mapNotNull null
        ReceiptEntry(
            documentId = parts[0],
            documentTitle = parts[1],
            page = parts[2].toIntOrNull() ?: return@mapNotNull null,
            shop = parts[3],
            date = try {
                parts[4].takeIf(String::isNotEmpty)?.let(LocalDate::parse)
            } catch (e: DateTimeParseException) {
                null
            },
            amount = parts[5],
            currency = parts[6],
        )
    }

    fun savePicked(documents: List<PickedDocument>): ArrayList<String> =
        documents.mapTo(ArrayList()) { listOf(it.id, it.title, it.pageCount).joinToString(SEPARATOR) }

    fun restorePicked(saved: List<String>): List<PickedDocument> = saved.mapNotNull { line ->
        val parts = line.split(SEPARATOR).takeIf { it.size == 3 } ?: return@mapNotNull null
        PickedDocument(parts[0], parts[1], parts[2].toIntOrNull() ?: 0)
    }

    /** "Unit separator": nobody types it. */
    private const val SEPARATOR = "\u001F"
}
