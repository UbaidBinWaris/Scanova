package app.scanova.feature.scan.book

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FoldFinderTest {

    private val width = 640
    private val height = 456

    /** An open book's spread: paper, lines of text on both pages, and what [shade] does to the light at (x, y), both 0..1. */
    private fun spread(shade: (x: Double, y: Double) -> Double): ByteArray = ByteArray(width * height) { index ->
        val x = (index % width + 0.5) / width
        val y = (index / width + 0.5) / height
        val inText = (x in 0.06..0.45 || x in 0.55..0.94) && y in 0.1..0.9
        // Lines of print: six rows of ink, nine of paper, with gaps between the words.
        val ink = inText && (index / width) % 15 < 6 && (index % width) % 23 < 18
        ((if (ink) 60.0 else 236.0) * shade(x, y)).roundToInt().coerceIn(0, 255).toByte()
    }

    private fun shadowAt(fold: Double, x: Double, depth: Double = 0.4, spread: Double = 0.012): Double {
        val distance = (x - fold) / spread
        return 1.0 - depth * exp(-distance * distance)
    }

    private fun find(picture: ByteArray) = FoldFinder.find(picture, width, height)

    @Test
    fun `the shadow at the spine is the fold, also off the middle`() {
        listOf(0.42, 0.47, 0.5, 0.56).forEach { place ->
            val fold = find(spread { x, _ -> shadowAt(place, x) })
            assertNotNull("fold at $place", fold)
            assertEquals(place, fold!!.top, 0.008)
            assertEquals(place, fold.bottom, 0.008)
        }
    }

    @Test
    fun `a slanted fold is followed`() {
        val fold = find(spread { x, y -> shadowAt(0.485 + 0.03 * y, x) })!!
        assertEquals(0.485, fold.top, 0.01)
        assertEquals(0.515, fold.bottom, 0.01)
    }

    @Test
    fun `text beside a faint fold does not mislead`() {
        // Text columns are darker on average than this fold, but they have white gaps.
        val fold = find(spread { x, _ -> shadowAt(0.51, x, depth = 0.12) })!!
        assertEquals(0.51, fold.top, 0.01)
    }

    @Test
    fun `without a shadow there is no fold`() {
        assertNull(find(spread { _, _ -> 1.0 }))
    }

    @Test
    fun `one page in the shade is a step, not a fold`() {
        assertNull(find(spread { x, _ -> if (x < 0.5) 1.0 else 0.7 }))
        // Light falling off slowly across the book is no fold either.
        assertNull(find(spread { x, _ -> 1.0 - 0.4 * x }))
    }

    @Test
    fun `a thin printed line near the middle is not the fold`() {
        val line = 0.545
        val fold = find(spread { x, _ -> if (abs(x - line) < 0.001) 0.3 else shadowAt(0.495, x) })!!
        assertEquals(0.495, fold.top, 0.01)
        assertEquals(0.495, fold.bottom, 0.01)
    }

    @Test
    fun `a dark column far from the middle is not looked at`() {
        assertNull(find(spread { x, _ -> shadowAt(0.25, x) }))
    }

    @Test
    fun `pictures too small to judge give no answer`() {
        assertNull(FoldFinder.find(ByteArray(20 * 20), 20, 20))
        assertNull(FoldFinder.find(ByteArray(10), width, height))
    }
}
