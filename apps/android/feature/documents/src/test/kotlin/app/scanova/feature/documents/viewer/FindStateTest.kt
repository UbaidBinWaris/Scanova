package app.scanova.feature.documents.viewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindStateTest {
    private fun place(page: Int, left: Float = 0f) = FoundPlace(page, listOf(PageBox(left, 0f, 0.1f, 0.1f)))

    private fun progress(vararg places: FoundPlace, done: Boolean = false, anyText: Boolean = true) =
        FindProgress(places.toList(), pagesRead = 1, done = done, anyText = anyText)

    @Test
    fun `the first place found is shown and stays shown while earlier pages are read`() {
        val first = FindState("bill").updated(progress(place(3)))
        assertEquals(1, first.moves)
        val later = first.updated(progress(place(0), place(1), place(3), done = true))
        assertEquals(place(3), later.current)
        assertEquals(2, later.position)
        assertEquals("the page is not turned again", 1, later.moves)
        assertNull(later.pagesRead)
    }

    @Test
    fun `next and previous go round and round`() {
        val state = FindState("bill").updated(progress(place(0), place(0, 0.5f), place(4), done = true))
        assertEquals(listOf(1, 2, 0), generateSequence(state.stepped(1)) { it.stepped(1) }.take(3).map { it.position }.toList())
        assertEquals(2, state.stepped(-1).position)
        assertEquals(state, state.copy(places = emptyList()).stepped(1).copy(places = state.places))
    }

    @Test
    fun `no text is only said once every page was read`() {
        assertTrue(FindState("bill").updated(progress(anyText = false)).anyText)
        assertFalse(FindState("bill").updated(progress(anyText = false, done = true)).anyText)
    }

    @Test
    fun `a zoomed page moves to a found word, as far as its edges allow`() {
        val page = Size(1000f, 1400f)
        val viewport = Size(1000f, 1800f)
        val zoomed = PageTransform(scale = 3f)
        val inTheMiddle = zoomed.centeredOn(0.4f, 0.6f, page, viewport).offset
        assertEquals(300f, inTheMiddle.x, 0.01f)
        assertEquals(-420f, inTheMiddle.y, 0.01f)
        assertEquals(Offset(1000f, 1200f), zoomed.centeredOn(0f, 0f, page, viewport).offset)
    }
}
