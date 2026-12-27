package app.scanova.core.ml.insight

import java.math.BigDecimal
import java.time.LocalDate

/** What a receipt says. Anything it does not say, or that could not be read, is null: a person fills it in. */
data class ReceiptDetails(
    val shop: String?,
    val date: LocalDate?,
    val total: BigDecimal?,
    /** ISO code, such as "EUR". */
    val currency: String?,
)

/** A receipt and where in its document it starts. */
data class PlacedReceipt(
    /** Zero-based. */
    val firstPage: Int,
    val details: ReceiptDetails,
)

/**
 * Reads shop, date and total from the rows of a receipt (`TextRows`), with
 * rules that can be followed and are measured by `ReceiptReaderTest`. The
 * total is the amount next to the word that names it best ("Net payable"
 * before "Total" before "Amount"); what was paid, by card or as cash less
 * change, settles which of several it is.
 */
object ReceiptReader {
    /**
     * The receipts of a document. Several receipts scanned one after the other
     * are told apart by their totals; a long one may only have it on its last page.
     *
     * @param homeCurrency the reader's own currency, for signs that several countries share.
     */
    fun receipts(pages: List<List<String>>, homeCurrency: String?): List<PlacedReceipt> {
        val found = ArrayList<PlacedReceipt>()
        var first = 0
        val rows = ArrayList<String>()
        pages.forEachIndexed { index, page ->
            if (rows.isEmpty()) first = index
            rows += page
            val details = read(rows, homeCurrency)
            // Without a total the receipt goes on, on the next page.
            if (details.total != null) {
                found += PlacedReceipt(first, details)
                rows.clear()
            }
        }
        // Pages after the last total: terms and coupons are no receipt, but one whose total could not be
        // read is. It is listed without, rather than left out where nobody would notice.
        if (found.isEmpty()) {
            found += PlacedReceipt(0, read(rows, homeCurrency))
        } else if (rows.any { row -> Money.find(row).any { it.looksLikeMoney } }) {
            read(rows, homeCurrency).takeIf { it.date != null }?.let { found += PlacedReceipt(first, it) }
        }
        return found
    }

    fun read(rows: List<String>, homeCurrency: String?): ReceiptDetails {
        val text = rows.joinToString("\n")
        val total = total(rows)
        val currency = total?.currency ?: rows.firstNotNullOfOrNull(Money::currency)
        return ReceiptDetails(
            shop = TitleBuilder.shop(text),
            date = DateFinder.pick(text)?.date,
            total = total?.value,
            currency = currency?.code(homeOf(text) ?: homeCurrency),
        )
    }

    /** Tax numbers tell whose rupees they are. */
    private fun homeOf(text: String): String? {
        val words = MatchText.of(text)
        return when {
            PAKISTAN.any(words::contains) -> "PKR"
            INDIA.any(words::contains) -> "INR"
            else -> null
        }
    }

    private class Candidate(val amount: FoundAmount, val rank: Int)

    private fun total(rows: List<String>): FoundAmount? {
        val candidates = ArrayList<Candidate>()
        val paid = ArrayList<FoundAmount>()
        var cash: BigDecimal? = null
        var change: BigDecimal? = null
        rows.forEachIndexed { index, row ->
            val words = MatchText.of(row)
            val rank = rank(words)
            val kind = if (rank > 0) null else payment(words)
            if (rank == 0 && kind == null) return@forEachIndexed
            val amount = amountOf(row) ?: rows.getOrNull(index + 1)?.takeIf(::isOnlyAmount)?.let(::amountOf) ?: return@forEachIndexed
            when (kind) {
                null -> candidates += Candidate(amount, if (amount.looksLikeMoney) rank else rank - 1)
                Payment.CARD -> paid += amount
                Payment.CASH -> cash = amount.value
                Payment.CHANGE -> change = amount.value.abs()
            }
        }
        val spent = cash?.let { given -> change?.let(given::minus) }?.takeIf { it.signum() > 0 }
        val settled = paid.map { it.value } + listOfNotNull(spent)
        val best = candidates.maxWithOrNull(
            compareBy<Candidate> { candidate -> settled.any { it.compareTo(candidate.amount.value) == 0 } }
                .thenBy { it.rank }
                .thenBy { it.amount.value },
        )
        return best?.amount ?: paid.lastOrNull() ?: spent?.let { FoundAmount(it, null, looksLikeMoney = true) }
    }

    /** The amount a row ends with; a count or a percentage before it is passed over. */
    private fun amountOf(row: String): FoundAmount? {
        val amounts = Money.find(row)
        return amounts.lastOrNull { it.looksLikeMoney } ?: amounts.lastOrNull()
    }

    private fun isOnlyAmount(row: String): Boolean =
        Money.find(row).any { it.looksLikeMoney } && row.split(' ').all { CurrencyMark.of(it) != null || it.any(Char::isDigit) }

    /** How well a row names the total: 0 for not at all. */
    private fun rank(words: MatchText): Int = when {
        NOT_THE_TOTAL.any(words::contains) -> 0
        BEST.any(words::contains) -> 4
        TAX.any(words::contains) && INCLUDING.none(words::contains) -> 0
        TOTAL.any(words::contains) -> 3
        WEAK.any(words::contains) && payment(words) == null -> 2
        else -> 0
    }

    private enum class Payment { CARD, CASH, CHANGE }

    private fun payment(words: MatchText): Payment? = when {
        CHANGE.any(words::contains) -> Payment.CHANGE
        CASH.any(words::contains) -> Payment.CASH
        CARD.any(words::contains) -> Payment.CARD
        else -> null
    }

    private fun folded(vararg phrases: String): List<String> = phrases.map(MatchText::fold)

    private val BEST = folded(
        "grand total", "net total", "net payable", "net amount", "amount payable", "total payable", "total due", "amount due",
        "balance due", "total to pay", "to pay", "total amount", "total sale", "total paid", "amount paid", "invoice total", "bill total",
        "bill amount", "order total", "total charged", "total charge",
    )
    private val TOTAL = folded("total", "totals")
    private val WEAK = folded("amount", "amt", "sum", "sale", "payable")
    private val NOT_THE_TOTAL = folded(
        "sub total", "subtotal", "total items", "total item", "total qty", "total quantity", "total pcs", "total savings", "total saving",
        "you saved", "total discount", "discount", "total excl", "total excluding", "total before", "excl tax", "points", "tendered",
        "amount tendered", "amount received", "previous balance", "gross total",
    )
    private val TAX = folded("tax", "vat", "gst", "sst", "service charge", "tip")
    private val INCLUDING = folded("incl", "including", "inclusive", "inc", "with tax", "after tax")
    private val CHANGE = folded("change", "change due", "return", "returned", "balance", "cash back", "refund due")
    private val CASH = folded("cash", "tendered", "received", "cash received", "cash paid", "paid cash", "given")
    private val CARD = folded("visa", "mastercard", "master card", "debit card", "credit card", "card", "amex", "maestro", "paid", "easypaisa", "jazzcash", "apple pay", "google pay", "contactless")
    private val PAKISTAN = folded("ntn", "strn", "fbr", "pkr", "pakistan", "karachi", "lahore", "islamabad", "rawalpindi")
    private val INDIA = folded("gstin", "cgst", "sgst", "inr", "india", "fssai")
}
