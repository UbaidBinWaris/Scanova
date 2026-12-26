package app.scanova.core.ml.insight

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderFinderTest {
    private val today = LocalDate.of(2026, 11, 10)

    private fun find(type: DocumentType, text: String): ReminderHint? = ReminderFinder.find(type, text, today)

    private fun due(text: String): ReminderHint = ReminderHint(LocalDate.parse(text), ReminderHintKind.DUE)

    private fun expiry(text: String): ReminderHint = ReminderHint(LocalDate.parse(text), ReminderHintKind.EXPIRY)

    /** Every sample document of the evaluation, so a new rule cannot start guessing somewhere unnoticed. */
    @Test
    fun `finds the day on every sample that has one, and nothing on the others`() {
        val expected = mapOf(
            "electricity bill" to due("2026-11-20"),
            "electricity bill in capitals, two-digit year" to due("2026-11-15"),
            "gas bill" to due("2026-11-18"),
            "telephone and broadband bill" to due("2026-11-16"),
            "mobile postpaid bill" to due("2026-11-15"),
            "gas bill in capitals" to due("2026-11-12"),
            "design studio invoice with bill from and bill to" to due("2026-11-16"),
            "software subscription invoice" to due("2026-11-14"),
            "credit card statement" to due("2026-11-15"),
            "meeting notes" to due("2026-11-30"),
            "national identity card" to expiry("2031-01-10"),
            "driving licence" to expiry("2029-03-02"),
            "student card" to expiry("2027-06-30"),
            "foreign resident identity card" to expiry("2028-03-12"),
            "US driver license" to expiry("2029-08-31"),
        )
        val found = (EVALUATION_SET + HELD_OUT_SET + FRESH_SET)
            .mapNotNull { sample -> find(sample.type, sample.text)?.let { sample.name to it } }
            .toMap()
        assertEquals(expected, found)
    }

    @Test
    fun `headings above a table are matched to its dates in order`() {
        assertEquals(due("2026-11-20"), find(DocumentType.BILL, "Issue Date Due Date\n05/11/2026 20/11/2026"))
        assertEquals(due("2026-11-20"), find(DocumentType.BILL, "Issue Date\nDue Date\n\n05/11/2026\n20/11/2026"))
        assertEquals(expiry("2031-01-10"), find(DocumentType.ID_CARD, "Date of Issue\nDate of Expiry\n10.01.2021\n10.01.2031"))
    }

    @Test
    fun `two labels on one line keep their own dates`() {
        assertEquals(
            due("2026-11-20"),
            find(DocumentType.INVOICE, "Invoice Date: 12/11/2026   Due Date: 20/11/2026"),
        )
    }

    @Test
    fun `headings that do not match the dates one to one are not guessed at`() {
        assertNull(find(DocumentType.OTHER, "Issue Date Due Date Amount\n20/11/2026"))
    }

    @Test
    fun `validity from and to`() {
        assertEquals(expiry("2027-10-31"), find(DocumentType.OTHER, "Policy valid from 01/11/2026 to 31/10/2027"))
        assertNull(find(DocumentType.OTHER, "Valid from 01/12/2026"))
    }

    @Test
    fun `a card runs out on the last day of the month it names`() {
        assertEquals(expiry("2027-06-30"), find(DocumentType.OTHER, "VALID THRU 06/27"))
        assertEquals(expiry("2028-02-29"), find(DocumentType.ID_CARD, "Expiry: Feb 2028"))
        // Without a label "11/26" may be anything.
        assertNull(find(DocumentType.OTHER, "Page 11/26"))
    }

    @Test
    fun `without a readable label a card's or bill's only future date is taken`() {
        assertEquals(expiry("2031-01-10"), find(DocumentType.ID_CARD, "14.08.1995\n10.01.2021\n10.01.2031"))
        assertEquals(due("2026-11-20"), find(DocumentType.BILL, "05/11/2026\n20/11/2026"))
        // Two candidates: better silent than wrong.
        assertNull(find(DocumentType.BILL, "20/11/2026\n30/11/2026"))
        // Other papers are full of dates that mean nothing here.
        assertNull(find(DocumentType.LETTER, "The meeting is on 20/11/2026"))
    }

    @Test
    fun `the end of a billing period is not the day the bill is due`() {
        assertNull(find(DocumentType.BILL, "Billing Period: 1 Nov 2026 - 30 Nov 2026"))
    }

    @Test
    fun `what is past or absurdly far away is not worth a reminder`() {
        assertNull(find(DocumentType.BILL, "Due Date: 09/11/2026"))
        assertEquals(due("2026-11-10"), find(DocumentType.BILL, "Due Date: 10/11/2026"))
        // The label is there, only in the past: the other date must not take its place.
        assertNull(find(DocumentType.BILL, "Due Date: 01/11/2026\nNext reading 28/11/2026"))
        assertNull(find(DocumentType.ID_CARD, "Date of Expiry: 31.12.2099"))
        assertNull(find(DocumentType.INVOICE, "Due Date: 20/11/2062"))
    }

    @Test
    fun `receipts and prescriptions never suggest a reminder`() {
        assertNull(find(DocumentType.RECEIPT, "Change Due 20/11/2026"))
        assertNull(find(DocumentType.PRESCRIPTION, "Tab. Panadol EXP 06/2027"))
    }

    @Test
    fun `due to is a reason, not a day`() {
        assertNull(find(DocumentType.LETTER, "Closed due to repairs 20/11/2026"))
    }

    @Test
    fun `label mix-ups of text recognition are understood`() {
        assertEquals(expiry("2029-03-02"), find(DocumentType.ID_CARD, "VaIid UntiI: O2-O3-2029"))
        assertEquals(due("2026-11-18"), find(DocumentType.BILL, "Pay By: 18 Nov 2026"))
    }
}
