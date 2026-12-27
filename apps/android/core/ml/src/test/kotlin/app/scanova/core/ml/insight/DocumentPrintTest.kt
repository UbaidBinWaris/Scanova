package app.scanova.core.ml.insight

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPrintTest {

    private val samples = EVALUATION_SET.map { it.name to TextPrint.of(it.text) }

    @Test
    fun `no two different documents are taken for the same`() {
        for ((index, sample) in samples.withIndex()) {
            for (other in samples.drop(index + 1)) {
                assertFalse("${sample.first} / ${other.first}", sample.second.matches(other.second))
            }
        }
    }

    @Test
    fun `a document scanned again is recognised, although it reads a little differently`() {
        val random = Random(7)
        val telling = EVALUATION_SET.filter { TextPrint.of(it.text).isTelling }
        val found = telling.count { TextPrint.of(it.text).matches(TextPrint.of(misread(it.text, random))) }
        println("Scanned again: $found of ${telling.size} recognised")
        assertTrue("$found of ${telling.size}", found >= telling.size * 0.85)
    }

    @Test
    fun `next month's bill is another document`() {
        val bill = TextPrint.of(BILL)
        assertTrue(bill.matches(TextPrint.of(BILL)))
        assertFalse(bill.matches(TextPrint.of(BILL.replace("12/11/2026", "12/12/2026").replace("28/11/2026", "28/12/2026"))))
        assertFalse(bill.matches(TextPrint.of(BILL.replace("4,310.00", "4,870.00"))))
    }

    @Test
    fun `a date the phone could not read on one of them does not matter`() {
        assertTrue(TextPrint.of(BILL).matches(TextPrint.of(BILL.replace("28/11/2026", "28/1"))))
    }

    @Test
    fun `a part of a document is not the document`() {
        val half = BILL.lines().take(BILL.lines().size / 2).joinToString("\n")
        assertFalse(TextPrint.of(BILL).matches(TextPrint.of(half)))
    }

    @Test
    fun `a few words are not enough to go by`() {
        val note = TextPrint.of("Milk\nBread\nCall Sara")
        assertFalse(note.isTelling)
        assertFalse(note.matches(note))
    }

    /** What another scan does to a text: some words lose or change a letter, a few disappear. */
    private fun misread(text: String, random: Random): String = text.lines().joinToString("\n") { line ->
        line.split(' ').mapNotNull { word ->
            when {
                random.nextInt(100) < 2 -> null
                random.nextInt(100) < 5 && word.length > 3 && word.none(Char::isDigit) -> word.replaceRange(1, 2, "")
                else -> word
            }
        }.joinToString(" ")
    }

    private companion object {
        val BILL = """
            CITY POWER COMPANY
            Electricity bill for your home
            Customer: Ahmed Raza, House 14, Street 9, Lahore
            Customer number 0400 1234 5678
            Issue date: 12/11/2026
            Due date: 28/11/2026
            Units used 184
            Charges for electricity 3,650.00
            Taxes and fees 660.00
            Amount payable 4,310.00
            Please pay before the due date at any bank branch or online.
            Questions? Call 0800 99887 every day from 8 to 20.
        """.trimIndent()
    }
}

class PicturePrintTest {

    private val side = PicturePrint.GRID

    /** A soft picture: a few round spots, dark or light. */
    private fun picture(seed: Int): IntArray {
        val random = Random(seed)
        val spots = List(9) { Triple(random.nextInt(side), random.nextInt(side), random.nextInt(-90, 90)) }
        return IntArray(side * side) { at ->
            val x = at % side
            val y = at / side
            (128 + spots.sumOf { (cx, cy, strength) -> strength / (1.0 + ((x - cx) * (x - cx) + (y - cy) * (y - cy)) / 6.0) }).toInt().coerceIn(0, 255)
        }
    }

    @Test
    fun `the same picture is recognised, brighter and with some grain`() {
        val random = Random(3)
        for (seed in 1..40) {
            val before = picture(seed)
            val again = IntArray(before.size) { (before[it] * 0.9 + 22 + random.nextInt(-2, 3)).toInt().coerceIn(0, 255) }
            assertTrue("picture $seed", PicturePrint.of(before).matches(PicturePrint.of(again)))
        }
    }

    @Test
    fun `different pictures are not`() {
        val prints = (1..40).map { PicturePrint.of(picture(it)) }
        val alike = prints.indices.sumOf { i -> prints.drop(i + 1).count { prints[i].matches(it) } }
        assertEquals(0, alike)
    }

    @Test
    fun `nearly empty pages are not compared`() {
        val empty = IntArray(side * side) { 250 }
        val speck = empty.copyOf().also { it[40] = 90 }
        assertFalse(PicturePrint.of(empty).matches(PicturePrint.of(empty)))
        assertFalse(PicturePrint.of(speck).matches(PicturePrint.of(speck)))
    }
}
