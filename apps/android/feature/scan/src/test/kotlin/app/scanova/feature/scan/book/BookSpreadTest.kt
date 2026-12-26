package app.scanova.feature.scan.book

import app.scanova.feature.scan.geometry.Homography
import app.scanova.feature.scan.geometry.Point2
import app.scanova.feature.scan.geometry.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSpreadTest {

    private val portrait = 3.0 / 4.0
    private val landscape = 4.0 / 3.0

    private fun box(left: Double, top: Double, right: Double, bottom: Double) =
        Quad(Point2(left, top), Point2(right, top), Point2(right, bottom), Point2(left, bottom))

    private fun assertNear(expected: Point2, actual: Point2, tolerance: Double = 1e-6) {
        assertEquals(expected.x, actual.x, tolerance)
        assertEquals(expected.y, actual.y, tolerance)
    }

    @Test
    fun `the guide is a centred, wide book that fits the frame either way`() {
        listOf(portrait, landscape, 1.0).forEach { aspect ->
            val guide = BookSpread.guide(aspect)
            assertEquals(0.5, (guide.topLeft.x + guide.bottomRight.x) / 2.0, 1e-9)
            assertEquals(0.5, (guide.topLeft.y + guide.bottomRight.y) / 2.0, 1e-9)
            assertTrue(guide.corners.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 })
            assertEquals(1.4, guide.topLength * aspect / guide.leftLength, 1e-9)
        }
    }

    @Test
    fun `the whole book in the guide counts, one of its pages does not`() {
        listOf(portrait, landscape).forEach { aspect ->
            val guide = BookSpread.guide(aspect)
            assertTrue(BookSpread.matchesGuide(guide, guide, aspect))
            val middle = (guide.topLeft.x + guide.topRight.x) / 2.0
            val left = box(guide.topLeft.x, guide.topLeft.y, middle, guide.bottomLeft.y)
            val right = box(middle, guide.topLeft.y, guide.topRight.x, guide.bottomLeft.y)
            assertFalse(BookSpread.matchesGuide(left, guide, aspect))
            assertFalse(BookSpread.matchesGuide(right, guide, aspect))
        }
    }

    @Test
    fun `a sheet of paper in the middle or a far-away book is not the book in the guide`() {
        val guide = BookSpread.guide(portrait)
        assertFalse(BookSpread.matchesGuide(box(0.2, 0.1, 0.8, 0.9), guide, portrait))
        assertFalse(BookSpread.matchesGuide(box(0.35, 0.45, 0.65, 0.55), guide, portrait))
    }

    @Test
    fun `seen from above, the pages meet at the fold`() {
        val (left, right) = BookSpread.split(box(0.1, 0.2, 0.9, 0.8), Fold(0.5, 0.45))
        assertNear(Point2(0.5, 0.2), left.topRight)
        assertNear(Point2(0.46, 0.8), left.bottomRight)
        assertEquals(left.topRight, right.topLeft)
        assertEquals(left.bottomRight, right.bottomLeft)
        assertNear(Point2(0.1, 0.2), left.topLeft)
        assertNear(Point2(0.9, 0.8), right.bottomRight)
    }

    @Test
    fun `in a photo taken at an angle the fold follows the perspective`() {
        // The right side of the book is further away and looks shorter, so its middle is seen nearer to that side.
        val book = Quad(Point2(0.05, 0.1), Point2(0.95, 0.3), Point2(0.95, 0.7), Point2(0.05, 0.9))
        val (left, right) = BookSpread.split(book, Fold.MIDDLE)
        assertTrue(left.topRight.x > 0.5)
        // Flattened, both pages are equally wide again.
        val flat = Homography.quadToRectangle(book, 1.0, 1.0)!!
        assertNear(Point2(0.5, 0.0), flat.map(left.topRight), 1e-9)
        assertNear(Point2(0.5, 1.0), flat.map(right.bottomLeft), 1e-9)
    }

    @Test
    fun `a page's own picture has room around the page, inside the photo`() {
        val page = box(0.02, 0.3, 0.5, 0.7)
        val region = BookSpread.regionOf(page)
        assertEquals(0.0, region.left, 1e-9)
        assertEquals(0.5 + 0.48 * 0.12, region.right, 1e-9)
        assertEquals(0.3 - 0.4 * 0.12, region.top, 1e-9)
        assertEquals(0.7 + 0.4 * 0.12, region.bottom, 1e-9)
        // The outline, told in the new picture, is still the same place in the photo.
        val local = region.local(page)
        local.corners.zip(page.corners).forEach { (inside, original) ->
            assertNear(original, Point2(region.left + inside.x * region.width, region.top + inside.y * region.height))
        }
    }

    @Test
    fun `a part of the upright photo is found again in the photo as stored`() {
        val region = Region(0.1, 0.2, 0.5, 0.6)
        assertEquals(region, region.asStored(0))
        // Stored lying on its side: 90° clockwise makes it upright, so upright-left is stored-bottom.
        val sideways = region.asStored(90)
        assertEquals(0.2, sideways.left, 1e-9)
        assertEquals(0.6, sideways.right, 1e-9)
        assertEquals(0.5, sideways.top, 1e-9)
        assertEquals(0.9, sideways.bottom, 1e-9)
        val upsideDown = region.asStored(180)
        assertEquals(0.5, upsideDown.left, 1e-9)
        assertEquals(0.4, upsideDown.top, 1e-9)
        assertEquals(0.8, upsideDown.bottom, 1e-9)
        val otherSide = region.asStored(270)
        assertEquals(0.4, otherSide.left, 1e-9)
        assertEquals(0.1, otherSide.top, 1e-9)
    }
}
