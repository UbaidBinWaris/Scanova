package app.scanova.core.designsystem.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTransformTest {
    // An A4-like page that fills the width of a taller screen area.
    private val page = Size(1000f, 1400f)
    private val viewport = Size(1000f, 1800f)

    private fun PageTransform.zoom(factor: Float, focus: Offset = Offset.Zero, pan: Offset = Offset.Zero) =
        transformedBy(factor, focus, pan, page, viewport)

    @Test
    fun `the spot under the fingers stays under them`() {
        val focus = Offset(200f, -300f)
        val before = PageTransform().zoom(3f)
        val after = before.zoom(1.5f, focus)
        // The same point of the page, measured from its centre at normal size.
        fun pointUnder(transform: PageTransform) = (focus - transform.offset) / transform.scale
        assertEquals(pointUnder(before).x, pointUnder(after).x, 0.01f)
        assertEquals(pointUnder(before).y, pointUnder(after).y, 0.01f)
    }

    @Test
    fun `zoom stays between normal size and the maximum`() {
        assertEquals(1f, PageTransform().zoom(0.3f).scale, 0f)
        assertEquals(PageTransform.MAX_ZOOM, PageTransform().zoom(50f).scale, 0f)
        assertFalse(PageTransform().isZoomed)
        assertTrue(PageTransform().zoom(2f).isZoomed)
    }

    @Test
    fun `the page never leaves a gap it could cover`() {
        val far = PageTransform().zoom(2f, pan = Offset(9_000f, -9_000f))
        assertEquals(Offset(500f, -500f), far.offset)
        // At this zoom the page is still shorter than the area, so it stays centred vertically.
        val slight = PageTransform().zoom(1.2f, pan = Offset(9_000f, 9_000f))
        assertEquals(100f, slight.offset.x, 0.01f)
        assertEquals(0f, slight.offset.y, 0.01f)
    }

    @Test
    fun `zooming out brings the page back to the middle`() {
        val corner = PageTransform().zoom(4f, pan = Offset(9_000f, 9_000f))
        assertEquals(PageTransform(), corner.zoom(0.01f, Offset(300f, 300f)))
    }

    @Test
    fun `a swipe turns the page only at the edge it moves away from`() {
        val normal = PageTransform()
        assertFalse(normal.canMoveSideways(-20f, page, viewport))
        assertFalse(normal.canMoveSideways(20f, page, viewport))
        val middle = normal.zoom(2f)
        assertTrue(middle.canMoveSideways(-20f, page, viewport))
        assertTrue(middle.canMoveSideways(20f, page, viewport))
        // Moved fully left: its right edge is on screen, so swiping on to the left is for the next page.
        val rightEdge = middle.movedTo(Offset(-9_000f, 0f), page, viewport)
        assertFalse(rightEdge.canMoveSideways(-20f, page, viewport))
        assertTrue(rightEdge.canMoveSideways(20f, page, viewport))
    }

    @Test
    fun `a zoomed page moves to a found word, as far as its edges allow`() {
        val zoomed = PageTransform(scale = 3f)
        val inTheMiddle = zoomed.centeredOn(0.4f, 0.6f, page, viewport).offset
        assertEquals(300f, inTheMiddle.x, 0.01f)
        assertEquals(-420f, inTheMiddle.y, 0.01f)
        assertEquals(Offset(1000f, 1200f), zoomed.centeredOn(0f, 0f, page, viewport).offset)
    }
}
