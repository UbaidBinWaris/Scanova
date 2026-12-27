package app.scanova.core.ml.insight

import java.math.BigDecimal

/** An amount written on a receipt. */
internal data class FoundAmount(
    val value: BigDecimal,
    /** ISO code of the currency written next to it ("PKR"), or null. */
    val currency: CurrencyMark?,
    /** Written like money: with cents, thousands separators or a currency. "3" could also be a count. */
    val looksLikeMoney: Boolean,
)

/** A currency as receipts write it. Some signs stand for several currencies. */
internal enum class CurrencyMark(val codes: List<String>) {
    DOLLAR(listOf("USD", "CAD", "AUD", "NZD", "SGD", "HKD")),
    RUPEE(listOf("PKR", "INR", "LKR", "NPR", "MUR")),
    EURO(listOf("EUR")),
    POUND(listOf("GBP")),
    YEN(listOf("JPY", "CNY")),
    LIRA(listOf("TRY")),
    PKR(listOf("PKR")),
    INR(listOf("INR")),
    USD(listOf("USD")),
    EUR(listOf("EUR")),
    GBP(listOf("GBP")),
    AED(listOf("AED")),
    SAR(listOf("SAR")),
    QAR(listOf("QAR")),
    CAD(listOf("CAD")),
    AUD(listOf("AUD")),
    CHF(listOf("CHF")),
    TRY(listOf("TRY")),
    ;

    /** The currency meant: [home], the reader's own, when the sign can stand for it. */
    fun code(home: String?): String = home?.takeIf(codes::contains) ?: codes.first()

    companion object {
        private val SIGNS = mapOf(
            "$" to DOLLAR, "€" to EURO, "£" to POUND, "¥" to YEN, "₹" to INR, "₨" to RUPEE, "₺" to LIRA,
            "rs" to RUPEE, "us$" to USD, "a$" to AUD, "c$" to CAD, "dhs" to AED, "dh" to AED, "sr" to SAR,
        )

        fun of(text: String): CurrencyMark? {
            val key = text.trim { it in ".:()=*/-" }.lowercase()
            return SIGNS[key] ?: entries.firstOrNull { it.name.length == 3 && it.name.equals(key, ignoreCase = true) }
        }
    }
}

/**
 * Finds amounts of money in a row of recognised text, however they are
 * written: 1,234.50 · 1.234,50 · 1 234,50 · 1,850 · Rs.970/- · £3.18.
 */
internal object Money {
    /** Digits the recogniser took for letters; only looked at between or next to real digits. */
    private val MISREAD = mapOf('O' to '0', 'o' to '0', 'l' to '1', 'I' to '1', '|' to '1')

    private val AMOUNT = Regex("^(\\D{0,4}?)(-?\\d[\\dOoIl|.,']*)(\\D{0,3})$")
    private val WITH_CENTS = Regex("^\\d{1,3}(?:([.,'])\\d{3})*[.,]\\d{2}$|^\\d+[.,]\\d{2}$")
    private val THOUSANDS = Regex("^\\d{1,3}(?:[.,']\\d{3})+$")
    private val WHOLE = Regex("^\\d{1,7}$")

    fun find(row: String): List<FoundAmount> {
        val words = joinThousands(row.split(' ').filter { it.isNotBlank() })
        return words.mapIndexedNotNull { index, word -> amount(word, words.getOrNull(index - 1), words.getOrNull(index + 1)) }
    }

    /** The first currency written on [row], alone or on an amount. */
    fun currency(row: String): CurrencyMark? {
        val words = row.split(' ').filter { it.isNotBlank() }
        return words.firstNotNullOfOrNull { word ->
            CurrencyMark.of(word) ?: AMOUNT.find(word)?.let { CurrencyMark.of(it.groupValues[1]) ?: CurrencyMark.of(it.groupValues[3]) }
        }
    }

    private fun amount(word: String, before: String?, after: String?): FoundAmount? {
        val (prefix, digits, suffix) = AMOUNT.find(word)?.destructured ?: return null
        val sign = CurrencyMark.of(prefix) ?: CurrencyMark.of(suffix)
        // "x2", "#10482", "16%", "345ml" are not amounts; "1.45 A" and "18.50*" are.
        val number = digits.map { MISREAD[it] ?: it }.joinToString("").trimEnd('.', ',', '\'')
        val negative = number.startsWith('-') || prefix.endsWith('-')
        val plain = number.removePrefix("-")
        val cents = WITH_CENTS.matches(plain)
        val thousands = THOUSANDS.matches(plain)
        if (!cents && !thousands && !WHOLE.matches(plain)) return null
        if (sign == null && !isDecoration(prefix) && !(cents && prefix.length <= 1)) return null
        if (sign == null && !isDecoration(suffix) && !(cents && suffix.length <= 1 && suffix != "%")) return null
        // "+92 300 1234567", "14:32" and "12-11-2026" do not get here; a percentage may have its sign as the next word.
        if (after == "%") return null
        val currency = sign ?: before?.let(CurrencyMark::of) ?: after?.let(CurrencyMark::of)
        val value = parse(plain, cents).let { if (negative) it.negate() else it }
        return FoundAmount(value, currency, looksLikeMoney = cents || thousands || currency != null)
    }

    private fun isDecoration(text: String): Boolean = text.none { it.isLetterOrDigit() || it in "%#@+" }

    private fun parse(number: String, cents: Boolean): BigDecimal {
        val digits = number.filter(Char::isDigit)
        val value = BigDecimal(digits)
        return if (cents) value.movePointLeft(2) else value
    }

    /**
     * One amount in two words: "1 234,50" (a comma before the cents goes with a space between the
     * thousands), and "3, 680" or "- 120", where the recogniser saw a gap that is not there.
     */
    private fun joinThousands(words: List<String>): List<String> {
        val joined = ArrayList<String>()
        for (word in words) {
            val last = joined.lastOrNull()
            when {
                last == null -> joined += word
                GROUP_WITH_CENTS.matches(word) && FIRST_GROUP.matches(last) -> joined[joined.lastIndex] = "$last.$word"
                AFTER_MARK.matches(word) && UP_TO_MARK.matches(last) -> joined[joined.lastIndex] = last + word
                last == "-" && STARTS_WITH_DIGIT.containsMatchIn(word) -> joined[joined.lastIndex] = last + word
                else -> joined += word
            }
        }
        return joined
    }

    private val FIRST_GROUP = Regex("^\\D{0,3}\\d{1,3}$")
    private val GROUP_WITH_CENTS = Regex("^\\d{3},\\d{2}\\D{0,3}$")

    /** "3," and "Rs.3,", but not a sentence that ends in a number: what follows must be a group of thousands or cents. */
    private val UP_TO_MARK = Regex("^\\D{0,4}-?\\d{1,3}(?:[.,]\\d{3})*[.,]$")
    private val AFTER_MARK = Regex("^(?:\\d{3}(?:[.,]\\d{2,3})*|\\d{2})\\D{0,3}$")
    private val STARTS_WITH_DIGIT = Regex("^\\d")
}
