package app.scanova.core.data.export

import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One line of the spreadsheet. What is not known stays an empty cell. */
data class ReceiptLine(
    val date: LocalDate?,
    val shop: String,
    val total: BigDecimal?,
    /** ISO code, such as "EUR"; empty when not known. */
    val currency: String,
    /** The document the receipt is in, to find it again. */
    val document: String,
)

/** The spreadsheet's words, in the phone's language. */
data class SpreadsheetWords(
    val sheet: String,
    val date: String,
    val shop: String,
    val total: String,
    val currency: String,
    val document: String,
    /** Stands before the sum of a currency. */
    val sum: String,
)

/**
 * Writes receipts as an Excel workbook (`.xlsx`), which Google Sheets,
 * LibreOffice and Numbers open as well: a ZIP of a few XML files (ECMA-376).
 * Dates and amounts are real dates and numbers, to sort and to calculate
 * with, and the sums below them are formulas. Text is stored as text, so a
 * shop called "=1+1" is never taken for a formula.
 */
object ReceiptSpreadsheet {
    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /** Writes [lines] in the order given; [output] is left open. */
    fun write(lines: List<ReceiptLine>, words: SpreadsheetWords, output: OutputStream) {
        val zip = ZipOutputStream(output)
        fun part(name: String, content: String) {
            // A fixed time: the file says nothing about when it was made.
            zip.putNextEntry(ZipEntry(name).apply { time = NO_TIME })
            zip.write((DECLARATION + content).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        part("[Content_Types].xml", CONTENT_TYPES)
        part("_rels/.rels", PACKAGE_LINKS)
        part("xl/workbook.xml", workbook(words.sheet))
        part("xl/_rels/workbook.xml.rels", WORKBOOK_LINKS)
        part("xl/styles.xml", STYLES)
        part("xl/worksheets/sheet1.xml", sheet(lines, words))
        zip.finish()
    }

    private fun sheet(lines: List<ReceiptLine>, words: SpreadsheetWords): String = buildString {
        append("<worksheet xmlns=\"$MAIN\">")
        // The headings stay in sight while the receipts scroll.
        append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        append("<cols>")
        COLUMN_WIDTHS.forEachIndexed { index, width ->
            append("<col min=\"${index + 1}\" max=\"${index + 1}\" width=\"$width\" customWidth=\"1\"/>")
        }
        append("</cols><sheetData><row r=\"1\">")
        text("A1", words.date, HEADING)
        text("B1", words.shop, HEADING)
        text("C1", words.total, HEADING_NUMBER)
        text("D1", words.currency, HEADING)
        text("E1", words.document, HEADING)
        append("</row>")
        lines.forEachIndexed { index, line ->
            val row = index + 2
            append("<row r=\"$row\">")
            line.date?.let { number("A$row", ChronoUnit.DAYS.between(DAY_ZERO, it).toString(), DATE) }
            text("B$row", line.shop, PLAIN)
            line.total?.let { number("C$row", it.toPlainString(), AMOUNT) }
            text("D$row", line.currency, PLAIN)
            text("E$row", line.document, PLAIN)
            append("</row>")
        }
        // An empty row, then one sum for each currency: amounts in different currencies are never added up.
        val last = lines.size + 1
        sums(lines).entries.forEachIndexed { index, (currency, sum) ->
            val row = last + 2 + index
            append("<row r=\"$row\">")
            text("B$row", words.sum, HEADING)
            append("<c r=\"C$row\" s=\"$SUM\"><f>SUMIF(D2:D$last,D$row,C2:C$last)</f><v>${sum.toPlainString()}</v></c>")
            text("D$row", currency, HEADING)
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    /** What the receipts of each currency add up to, the largest number of receipts first. Those without a currency are left out. */
    fun sums(lines: List<ReceiptLine>): Map<String, BigDecimal> = lines
        .filter { it.total != null && it.currency.isNotEmpty() }
        .groupBy { it.currency }
        .entries
        .sortedByDescending { it.value.size }
        .associate { (currency, group) -> currency to group.mapNotNull { it.total }.reduce(BigDecimal::add) }

    private fun StringBuilder.text(cell: String, value: String, style: Int) {
        if (value.isEmpty()) return
        append("<c r=\"$cell\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escaped(value.take(MAX_CELL_LENGTH))}</t></is></c>")
    }

    private fun StringBuilder.number(cell: String, value: String, style: Int) {
        append("<c r=\"$cell\" s=\"$style\"><v>$value</v></c>")
    }

    private fun workbook(sheet: String) =
        "<workbook xmlns=\"$MAIN\" xmlns:r=\"$LINKS\"><sheets><sheet name=\"${escaped(sheetName(sheet))}\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

    /** Excel refuses some characters in a sheet's name and more than 31 of them. */
    private fun sheetName(name: String): String =
        name.filterNot { it in "[]:*?/\\'" }.trim().take(MAX_SHEET_NAME).ifEmpty { "Sheet1" }

    /** Safe inside XML: marks escaped, characters XML 1.0 does not allow (control codes, half an emoji) left out. */
    private fun escaped(value: String): String = buildString(value.length) {
        var index = 0
        while (index < value.length) {
            val code = value.codePointAt(index)
            index += Character.charCount(code)
            when {
                code == '&'.code -> append("&amp;")
                code == '<'.code -> append("&lt;")
                code == '>'.code -> append("&gt;")
                code == '"'.code -> append("&quot;")
                code == TAB || code == LINE_FEED || code == CARRIAGE_RETURN -> append(' ')
                code in 0x20..0xD7FF || code in 0xE000..0xFFFD || code >= 0x10000 -> appendCodePoint(code)
            }
        }
    }

    /** Spreadsheets count days from here (Excel's "1 January 1900 is day 1", with its leap-year mistake). */
    private val DAY_ZERO: LocalDate = LocalDate.of(1899, 12, 30)

    /** 2 January 1980: in every time zone within the years a ZIP can hold. */
    private const val NO_TIME = 315_619_200_000L
    private const val MAX_SHEET_NAME = 31
    private const val MAX_CELL_LENGTH = 32_767
    private const val TAB = 0x9
    private const val LINE_FEED = 0xA
    private const val CARRIAGE_RETURN = 0xD

    /** In characters: date, shop, total, currency, document. */
    private val COLUMN_WIDTHS = listOf(12, 32, 14, 10, 44)

    // The order of <cellXfs> in STYLES.
    private const val PLAIN = 0
    private const val HEADING = 1
    private const val HEADING_NUMBER = 2
    private const val DATE = 3
    private const val AMOUNT = 4
    private const val SUM = 5

    private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val LINKS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
    private const val DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    private const val CONTENT_TYPES = "<Types xmlns=\"$PACKAGE/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
        "</Types>"

    private const val PACKAGE_LINKS = "<Relationships xmlns=\"$PACKAGE/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$LINKS/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"

    private const val WORKBOOK_LINKS = "<Relationships xmlns=\"$PACKAGE/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$LINKS/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"$LINKS/styles\" Target=\"styles.xml\"/></Relationships>"

    /** Number format 14 is the short date and 4 is "1,234.50", both as the reader's own country writes them. */
    private const val STYLES = "<styleSheet xmlns=\"$MAIN\">" +
        "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
        "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
        "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
        "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
        "<cellXfs count=\"6\">" +
        "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
        "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\"/></xf>" +
        "<xf numFmtId=\"14\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\"/></xf>" +
        "<xf numFmtId=\"4\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
        "<xf numFmtId=\"4\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/>" +
        "</cellXfs>" +
        "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
        "</styleSheet>"
}
