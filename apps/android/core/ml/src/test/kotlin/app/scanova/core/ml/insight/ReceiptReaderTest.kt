package app.scanova.core.ml.insight

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Measures [ReceiptReader] on every receipt of the evaluation sets, and on
 * slips written for it with the ways shops name and write a total. A wrong
 * total is worse than none (a missing one is marked for the person to fill
 * in), so none may be wrong.
 */
class ReceiptReaderTest {

    private class Slip(val name: String, val shop: String?, val date: String?, val total: String?, val currency: String?, val text: String)

    private fun read(text: String, home: String? = null): ReceiptDetails = ReceiptReader.read(Headings.lines(text), home)

    @Test
    fun `totals of the evaluation set's receipts`() {
        val expected = mapOf(
            "grocery receipt" to "1368.80",
            "restaurant receipt with FBR POS invoice number" to "2633.20",
            "pharmacy cash memo with OCR noise" to "485.00",
            "fuel station receipt" to "5450.00",
            "coffee shop receipt, US date" to "1155.00",
            "receipt with I read as l" to "2010.00",
            "sweets shop bill" to "1850",
            "UK supermarket receipt without the word receipt" to "3.18",
            "pharmacy sale invoice" to "1236.00",
            "supermarket slip with net payable" to "5290.00",
            "ride-hailing receipt" to "970",
            // Items first, then all amounts: without the rows of the paper nobody could tell. Better none than a wrong one.
            "receipt read out of order, items first" to null,
        )
        val receipts = (EVALUATION_SET + HELD_OUT_SET + FRESH_SET).filter { it.type == DocumentType.RECEIPT }
        assertEquals(expected.keys, receipts.map { it.name }.toSet())
        assertEquals(expected.mapValues { (_, value) -> value?.let(::BigDecimal) }, receipts.associate { it.name to read(it.text).total })
    }

    @Test
    fun `shops, dates, totals and currencies of other slips`() {
        val misses = SLIPS.mapNotNull { slip ->
            val found = read(slip.text)
            val wanted = ReceiptDetails(slip.shop, slip.date?.let(LocalDate::parse), slip.total?.let(::BigDecimal), slip.currency)
            "${slip.name}: $found, expected $wanted".takeIf { found != wanted }
        }
        assertTrue(misses.joinToString("\n"), misses.isEmpty())
    }

    @Test
    fun `a sign that several countries share means the reader's own currency`() {
        val slip = "Corner Store\nTotal $4.50"
        assertEquals("USD", read(slip).currency)
        assertEquals("CAD", read(slip, home = "CAD").currency)
        assertEquals("USD", read(slip, home = "EUR").currency)
        assertEquals("INR", read("Chai Point\nTotal Rs. 45.00", home = "INR").currency)
        // Its tax number says it is from Pakistan, wherever it is read.
        assertEquals("PKR", read("Chai Point\nNTN 1234567-8\nTotal Rs. 45.00", home = "INR").currency)
    }

    @Test
    fun `several receipts in one document are told apart by their totals`() {
        val pages = listOf(
            listOf("ALPHA MART", "Date: 02/11/2026", "Tea 100.00", "Total 100.00"),
            listOf("BETA BOOKS", "Date: 03/11/2026", "Novel 900.00", "Pen 50.00"),
            listOf("Notebook 150.00", "Total 1,100.00"),
            listOf("Terms and conditions apply"),
        )
        val found = ReceiptReader.receipts(pages, "PKR")
        assertEquals(listOf(0, 1), found.map { it.firstPage })
        assertEquals(listOf("Alpha Mart", "Beta Books"), found.map { it.details.shop })
        assertEquals(listOf(BigDecimal("100.00"), BigDecimal("1100.00")), found.map { it.details.total })
    }

    @Test
    fun `a document without a total is one receipt to complete by hand`() {
        val found = ReceiptReader.receipts(listOf(listOf("ALPHA MART", "faded"), listOf("more")), null).single()
        assertEquals(0, found.firstPage)
        assertNull(found.details.total)
        assertEquals(1, ReceiptReader.receipts(listOf(emptyList()), null).size)
    }

    @Test
    fun `a last receipt without a readable total is listed, not dropped`() {
        val pages = listOf(
            listOf("ALPHA MART", "Date: 02/11/2026", "Total 100.00"),
            listOf("CAFE MORGENROT", "28.11.2026 09:41", "2x Cappuccino 7,60", "faded 10,00"),
        )
        val last = ReceiptReader.receipts(pages, "EUR").last()
        assertEquals(1, last.firstPage)
        assertEquals("Cafe Morgenrot", last.details.shop)
        assertNull(last.details.total)
        // A coupon has amounts too, but nothing was bought on a day.
        assertEquals(1, ReceiptReader.receipts(listOf(pages[0], listOf("COUPON", "Save 5.00 on your next visit")), "EUR").size)
    }

    @Test
    fun `an amount the recogniser cut in two is one amount`() {
        val cut = mapOf(
            "NET PAYABLE Rs. 3, 680" to "3680", "Cash 4, 000" to "4000", "Discount - 120" to "-120", "Total 12. 93" to "12.93",
            "Total 1, 234.50" to "1234.50", "Items 2, 4.50" to "4.50",
        )
        assertEquals(cut.mapValues { (_, value) -> BigDecimal(value) }, cut.mapValues { (row, _) -> Money.find(row).last().value })
    }

    @Test
    fun `amounts are read however they are written`() {
        val written = mapOf(
            "1,234.50" to "1234.50", "1.234,50" to "1234.50", "1 234,50" to "1234.50", "1'234.50" to "1234.50", "12,50" to "12.50",
            "1,850" to "1850", "12,34,567.00" to null, "Rs.970/-" to "970", "£3.18" to "3.18", "€ 7,00" to "7.00", "185.OO" to "185.00",
            "-12.50" to "-12.50", "1.45A" to "1.45", "18.50*" to "18.50", "16%" to null, "345ml" to null, "x2" to null, "#10482" to null,
            "14:32" to null, "12/11/2026" to null, "021-34567890" to null,
        )
        assertEquals(written.mapValues { (_, value) -> value?.let(::BigDecimal) }, written.mapValues { (text, _) -> Money.find(text).lastOrNull()?.value })
    }

    private companion object {
        val SLIPS = listOf(
            Slip(
                "discount after the first total", "City Hardware", "2026-11-20", "1350.00", "USD",
                """
                CITY HARDWARE
                20 Nov 2026
                Drill 1,200.00
                Bits 300.00
                Total 1,500.00
                Discount 10% 150.00
                Net Total $1,350.00
                """,
            ),
            Slip(
                "the card slip says which total was paid", "Green Grocer", "2026-10-03", "18.40", "GBP",
                """
                GREEN GROCER
                03/10/2026 09:41
                Apples 6.20
                Cheese 14.20
                Total 20.40
                Total £18.40
                Visa Debit £18.40
                """,
            ),
            Slip(
                "tax summary below the total", "Kaufhaus Nord", "2026-09-07", "119.00", "EUR",
                """
                KAUFHAUS NORD
                07.09.2026
                Shoes 119,00
                TOTAL EUR 119,00
                VAT 19% 19,00
                Net 100,00
                Total VAT 19,00
                """,
            ),
            Slip(
                "thousands with a space", "Butik Centrum", "2026-08-14", "1234.50", "EUR",
                """
                BUTIK CENTRUM
                2026-08-14
                Jacket 1 234,50
                Total 1 234,50 EUR
                """,
            ),
            Slip(
                "count and total on one row", "Al Madina Traders", "2026-12-01", "4500", "AED",
                """
                AL MADINA TRADERS
                01-12-2026
                Total 3 AED 4,500
                Cash 5,000
                Change 500
                """,
            ),
            Slip(
                "total on the row below its word", "Sunny Side Diner", "2026-07-04", "42.75", "USD",
                """
                Sunny Side Diner
                Jul 4, 2026
                Burger 12.50
                Subtotal 38.00
                Tax 4.75
                TOTAL
                $42.75
                """,
            ),
            Slip(
                "only what was given and returned", "Bus Kiosk", null, "60.00", null,
                """
                BUS KIOSK
                Day pass
                Cash 100.00
                Change 40.00
                """,
            ),
            Slip(
                "no amount that can be trusted", "Corner Cafe", "2026-05-05", null, null,
                """
                CORNER CAFE
                05/05/2026
                2 Coffee 7.00
                1 Cake 4.50
                """,
            ),
            Slip(
                "total with tax included", "Paper & Pens", "2026-03-09", "27.99", "GBP",
                """
                Paper & Pens
                09/03/2026
                Total incl. VAT £27.99
                VAT 20% £4.67
                Total items: 4
                """,
            ),
        )
    }
}
