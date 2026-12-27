package app.scanova.core.ml.text

import kotlin.math.abs
import kotlin.math.min

/**
 * Puts words back into the rows a person sees. The recogniser reads a receipt
 * in blocks, first all the items and then all the prices; here "Total" and
 * the amount at the other edge of the paper are one row again.
 */
object TextRows {
    /** The rows of [words] from top to bottom, each read from left to right. */
    fun of(words: List<PlacedWord>): List<String> {
        val rows = ArrayList<MutableList<PlacedWord>>()
        // From left to right, each word joins the row whose last word is level with it: rows may run slightly uphill.
        for (word in words.filter { it.text.isNotBlank() && it.height > 0 }.sortedBy { it.left }) {
            val row = rows
                .filter { abs(it.last().middle - word.middle) <= min(it.last().height, word.height) * LEVEL }
                .minByOrNull { abs(it.last().middle - word.middle) }
            if (row != null) row += word else rows += mutableListOf(word)
        }
        return rows.sortedBy { row -> row.map { it.middle }.average() }.map { row -> row.joinToString(" ") { it.text } }
    }

    private val PlacedWord.middle: Float get() = top + height / 2

    /** How far apart, in heights of the smaller word, the middles of two words in one row may be. */
    private const val LEVEL = 0.6f
}
