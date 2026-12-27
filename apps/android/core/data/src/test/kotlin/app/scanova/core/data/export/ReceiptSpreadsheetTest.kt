package app.scanova.core.data.export

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ReceiptSpreadsheetTest {
    private val words = SpreadsheetWords("Receipts", "Date", "Shop", "Total", "Currency", "Document", "Sum")

    private fun line(
        shop: String = "Corner shop",
        total: String? = "12.50",
        currency: String = "EUR",
        date: LocalDate? = LocalDate.of(2026, 12, 27),
        document: String = "Receipt",
    ) = ReceiptLine(date, shop, total?.let(::BigDecimal), currency, document)

    private fun write(lines: List<ReceiptLine>, words: SpreadsheetWords = this.words): ByteArray =
        ByteArrayOutputStream().also { ReceiptSpreadsheet.write(lines, words, it) }.toByteArray()

    private fun parts(file: ByteArray): Map<String, ByteArray> = ZipInputStream(ByteArrayInputStream(file)).use { zip ->
        generateSequence { zip.nextEntry }.associate { it.name to zip.readBytes() }
    }

    private fun root(bytes: ByteArray): Element {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement
    }

    /** Every cell of the sheet by its name, "B2" to its element. */
    private fun cells(file: ByteArray): Map<String, Element> {
        val found = root(parts(file).getValue("xl/worksheets/sheet1.xml")).getElementsByTagNameNS("*", "c")
        return (0 until found.length).map { found.item(it) as Element }.associateBy { it.getAttribute("r") }
    }

    @Test
    fun `every part of the workbook is there and is valid XML`() {
        val parts = parts(write(listOf(line())))
        assertEquals(
            setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml"),
            parts.keys,
        )
        parts.values.forEach { root(it) }
    }

    @Test
    fun `dates and amounts are numbers to calculate with`() {
        val cells = cells(write(listOf(line())))
        // 27 December 2026 as spreadsheets count days.
        assertEquals("46383", cells.getValue("A2").textContent)
        assertEquals("", cells.getValue("A2").getAttribute("t"))
        assertEquals("12.50", cells.getValue("C2").textContent)
        assertEquals("", cells.getValue("C2").getAttribute("t"))
        assertEquals("Corner shop", cells.getValue("B2").textContent)
        assertEquals("inlineStr", cells.getValue("B2").getAttribute("t"))
    }

    @Test
    fun `what is not known stays empty`() {
        val cells = cells(write(listOf(line(shop = "", total = null, currency = "", date = null))))
        listOf("A2", "B2", "C2", "D2").forEach { assertNull(cells[it]) }
        assertEquals("Receipt", cells.getValue("E2").textContent)
    }

    @Test
    fun `each currency has a sum of its own that follows corrections`() {
        val file = write(
            listOf(line(total = "10.10"), line(total = "1850", currency = "PKR"), line(total = "0.20"), line(total = "5", currency = "")),
        )
        val cells = cells(file)
        // Four receipts in rows 2 to 5, an empty row, then the sums.
        assertNull(cells["B6"])
        assertEquals("SUMIF(D2:D5,D7,C2:C5)", (cells.getValue("C7").firstChild as Element).textContent)
        assertEquals("10.30", (cells.getValue("C7").lastChild as Element).textContent)
        assertEquals("EUR", cells.getValue("D7").textContent)
        assertEquals("1850", (cells.getValue("C8").lastChild as Element).textContent)
        assertEquals("PKR", cells.getValue("D8").textContent)
        assertNull(cells["C9"])
    }

    @Test
    fun `text from a receipt can break nothing`() {
        val shop = "=HYPERLINK(\"x\") <Tom & Söhne> \u0007\uD83D\uDED2 \uD83D"
        val cell = cells(write(listOf(line(shop = shop)))).getValue("B2")
        assertEquals("=HYPERLINK(\"x\") <Tom & Söhne> \uD83D\uDED2 ", cell.textContent)
        // Kept as text: there is no formula in the cell.
        assertEquals(0, cell.getElementsByTagNameNS("*", "f").length)
    }

    @Test
    fun `a sheet name Excel would refuse is made one it takes`() {
        val workbook = root(parts(write(listOf(line()), words.copy(sheet = "Receipts: [2026/12] and everything after"))).getValue("xl/workbook.xml"))
        val name = (workbook.getElementsByTagNameNS("*", "sheet").item(0) as Element).getAttribute("name")
        assertTrue(name.length <= 31)
        assertFalse(name.any { it in "[]:*?/\\'" })
    }

    @Test
    fun `the same receipts give the same file`() {
        val lines = listOf(line(), line(total = "3"))
        assertArrayEquals(write(lines), write(lines))
    }
}
