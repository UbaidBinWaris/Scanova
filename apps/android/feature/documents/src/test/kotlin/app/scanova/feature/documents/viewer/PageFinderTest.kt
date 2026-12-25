package app.scanova.feature.documents.viewer

import app.scanova.core.ml.text.PlacedWord
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFinderTest {
    private val read = mutableListOf<Int>()

    /** A document with one line per page; each letter is a hundredth of the page wide. */
    private fun finder(vararg lines: String, known: List<String> = emptyList()) =
        PageFinder(lines.size, known) { page ->
            read += page
            var left = 0f
            lines[page].split(' ').filter(String::isNotEmpty).map { word ->
                PlacedWord(word, left, 0.5f, word.length / 100f, 0.02f).also { left += (word.length + 1) / 100f }
            }
        }

    @Test
    fun `capitals, accents and printed quotes do not matter`() = runTest {
        val finder = finder("The Café’s ﬁnal BILL – 2026")
        listOf("cafe's", "FINAL bill", "bill - 2026", "  final   bill ").forEach { query ->
            assertEquals(query, 1, finder.find(query, 0).last().places.size)
        }
    }

    @Test
    fun `a match marks exactly the letters that were searched for`() = runTest {
        val place = finder("Invoice No4711").find("4711", 0).last().places.single()
        val box = place.boxes.single()
        assertEquals(0.10f, box.left, 0.0001f)
        assertEquals(0.04f, box.width, 0.0001f)
        assertEquals(0.5f, box.top, 0.0001f)
    }

    @Test
    fun `words next to each other are one place with a box around each`() = runTest {
        val places = finder("Rental agreement for a rental car").find("rental agreement", 0).last().places
        assertEquals(1, places.size)
        assertEquals(2, places.single().boxes.size)
    }

    @Test
    fun `words that are nowhere together are looked for one by one`() = runTest {
        val places = finder("Invoice from ACME", "Acme").find("acme invoice", 0).last().places
        assertEquals(listOf(0, 0, 1), places.map { it.page })
        assertEquals(1, finder("invoice").find("in invoice", 0).last().places.size)
    }

    @Test
    fun `the page on screen is read first and places stay in page order`() = runTest {
        val progress = finder("bill", "bill", "bill").find("bill", 1).toList()
        assertEquals(listOf(1, 2, 0), read)
        assertEquals(1, progress.first().places.single().page)
        assertEquals(listOf(0, 1, 2), progress.last().places.map { it.page })
        assertEquals(listOf(false, false, true), progress.map { it.done })
    }

    @Test
    fun `pages whose stored text cannot match are not read, and no page is read twice`() = runTest {
        val finder = finder("first bill", "nothing", "unknown bill", known = listOf("first bill", "nothing", ""))
        assertEquals(2, finder.find("bill", 0).last().places.size)
        assertEquals(listOf(0, 2), read)
        assertEquals(1, finder.find("first", 0).last().places.size)
        assertEquals(listOf(0, 2), read)
    }

    @Test
    fun `a phrase that was found ends the search`() = runTest {
        val progress = finder("rental agreement", "agreement").find("rental agreement", 0).last()
        assertTrue(progress.done)
        assertEquals(1, progress.places.size)
    }

    @Test
    fun `not found and no text at all are told apart`() = runTest {
        val notFound = finder("some words").find("other", 0).last()
        assertTrue(notFound.done && notFound.anyText && notFound.places.isEmpty())
        val noText = finder("", "").find("a phrase", 0).last()
        assertTrue(noText.done)
        assertFalse(noText.anyText)
    }

    @Test
    fun `an empty search does nothing`() = runTest {
        assertTrue(finder("text").find("   ", 0).toList().isEmpty())
        assertTrue(read.isEmpty())
    }
}
