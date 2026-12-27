package app.scanova.feature.tools.receipts

import app.scanova.core.ml.insight.PlacedReceipt
import app.scanova.core.ml.insight.ReceiptDetails
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptEntriesTest {
    private val document = PickedDocument("d1", "Groceries", 2)

    private fun entry(
        shop: String = "Corner shop",
        date: LocalDate? = LocalDate.of(2026, 12, 1),
        amount: String = "12.50",
        currency: String = "EUR",
        documentId: String = "d1",
        page: Int = 0,
    ) = ReceiptEntry(documentId, "Groceries", page, shop, date, amount, currency)

    @Test
    fun `amounts are understood however a country writes them`() {
        val expected = mapOf(
            "1850" to "1850", "1,850" to "1850", "1.850" to "1850", "1,234.50" to "1234.50", "1.234,50" to "1234.50",
            "1 234,5" to "1234.5", "12,34,567.00" to "1234567.00", "1'234.50" to "1234.50", "0.500" to "0.500", "-3.20" to "-3.20",
            " 7 " to "7", "1,234,567" to "1234567",
        )
        expected.forEach { (typed, value) -> assertEquals(typed, BigDecimal(value), Amounts.parse(typed)) }
    }

    @Test
    fun `money with three decimals keeps them`() {
        assertEquals(BigDecimal("1.850"), Amounts.parse("1.850", "KWD"))
        assertEquals(BigDecimal("1850"), Amounts.parse("1.850", "EUR"))
    }

    @Test
    fun `what is no amount is not taken for one`() {
        listOf("", " ", ".", ",50", "12.", "abc", "12abc", "1.2.3", "1,23,4", "--5", "1.23456").forEach { assertNull(it, Amounts.parse(it)) }
    }

    @Test
    fun `what was read becomes lines to correct`() {
        val read = listOf(
            PlacedReceipt(0, ReceiptDetails("Imtiaz", LocalDate.of(2026, 11, 3), BigDecimal("970"), "PKR")),
            PlacedReceipt(1, ReceiptDetails(null, null, null, null)),
        )
        val (first, second) = ReceiptEntries.of(document, read)
        assertEquals("970", first.amount)
        assertTrue(first.isComplete)
        assertEquals("", second.shop + second.amount + second.currency)
        assertFalse(second.isComplete)
        assertFalse(first.id == second.id)
    }

    @Test
    fun `a missing currency is the usual one, or else the one of the phone's country`() {
        val entries = listOf(entry(currency = "PKR"), entry(currency = "PKR", page = 1), entry(currency = "EUR", page = 2), entry(currency = "", page = 3))
        assertEquals("PKR", ReceiptEntries.arranged(entries, "GBP").first { it.page == 3 }.currency)
        assertEquals("GBP", ReceiptEntries.arranged(listOf(entry(currency = "")), "GBP").single().currency)
        assertEquals("", ReceiptEntries.arranged(listOf(entry(currency = "")), null).single().currency)
    }

    @Test
    fun `receipts with something missing come first, then the oldest`() {
        val entries = listOf(
            entry(date = LocalDate.of(2026, 12, 9), page = 0),
            entry(date = LocalDate.of(2026, 12, 2), page = 1),
            entry(amount = "", page = 2),
        )
        assertEquals(listOf(2, 1, 0), ReceiptEntries.arranged(entries, "EUR").map { it.page })
    }

    @Test
    fun `the spreadsheet is in order of date and says where a receipt is`() {
        val lines = ReceiptEntries.lines(
            listOf(entry(date = null, shop = " No date "), entry(date = LocalDate.of(2026, 12, 9), page = 2), entry(date = LocalDate.of(2026, 1, 9))),
        ) { title, page -> "$title, page $page" }
        assertEquals(listOf(LocalDate.of(2026, 1, 9), LocalDate.of(2026, 12, 9), null), lines.map { it.date })
        assertEquals(listOf("Groceries", "Groceries, page 3", "Groceries"), lines.map { it.document })
        assertEquals("No date", lines.last().shop)
    }

    @Test
    fun `corrections survive the app being ended`() {
        val entries = listOf(entry(shop = "Tom, Dick: & Söhne\t|"), entry(date = null, amount = "12.", currency = "", page = 1))
        assertEquals(entries, ReceiptEntries.restore(ReceiptEntries.save(entries)))
        assertEquals(listOf(document), ReceiptEntries.restorePicked(ReceiptEntries.savePicked(listOf(document))))
        assertEquals(emptyList<ReceiptEntry>(), ReceiptEntries.restore(listOf("", "nonsense")))
    }

    @Test
    fun `the phone's country has a currency, or none`() {
        assertEquals("PKR", homeCurrency(Locale.forLanguageTag("en-PK")))
        assertEquals("EUR", homeCurrency(Locale.GERMANY))
        assertNull(homeCurrency(Locale.ENGLISH))
    }
}
