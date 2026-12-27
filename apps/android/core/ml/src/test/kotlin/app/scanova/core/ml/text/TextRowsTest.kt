package app.scanova.core.ml.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextRowsTest {

    private fun word(text: String, left: Float, top: Float, height: Float = 0.02f) = PlacedWord(text, left, top, 0.1f, height)

    @Test
    fun `items and prices read in two blocks are rows again`() {
        val words = listOf(
            word("Milk", 0.1f, 0.10f), word("Bread", 0.1f, 0.14f), word("Total", 0.1f, 0.18f),
            word("560.00", 0.8f, 0.101f), word("180.00", 0.8f, 0.139f), word("740.00", 0.8f, 0.181f),
        )
        assertEquals(listOf("Milk 560.00", "Bread 180.00", "Total 740.00"), TextRows.of(words))
    }

    @Test
    fun `rows that run uphill stay together`() {
        // Every word a little higher than the one before: at the right edge a row is as high as its neighbour began.
        val words = (0 until 3).flatMap { row -> (0 until 8).map { word("${row}x$it", 0.1f * it, 0.1f + 0.03f * row - 0.004f * it) } }
        assertEquals((0 until 3).map { row -> (0 until 8).joinToString(" ") { "${row}x$it" } }, TextRows.of(words))
    }

    @Test
    fun `large and small print on one line is one row`() {
        val words = listOf(word("TOTAL", 0.1f, 0.10f, height = 0.04f), word("EUR", 0.5f, 0.115f, height = 0.02f), word("12.50", 0.8f, 0.10f, height = 0.04f))
        assertEquals(listOf("TOTAL EUR 12.50"), TextRows.of(words))
    }

    @Test
    fun `nothing gives nothing`() {
        assertEquals(emptyList<String>(), TextRows.of(emptyList()))
        assertEquals(emptyList<String>(), TextRows.of(listOf(word(" ", 0f, 0f))))
    }
}
