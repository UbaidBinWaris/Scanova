package app.scanova.feature.scan.editor

import app.scanova.core.data.model.MarkupStroke
import app.scanova.core.data.model.MarkupTool
import app.scanova.core.data.model.PageEdit
import app.scanova.core.data.model.PagePoint
import app.scanova.core.data.signature.Signature
import app.scanova.feature.scan.render.MarkupGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacingTest {

    private val a4 = 210f / 297f
    private val ink = 0xFF1A1C22L
    private val signature = Signature(listOf(listOf(PagePoint(0f, 0f), PagePoint(1f, 1f)), listOf(PagePoint(0.5f, 0.5f))), aspect = 3f)
    private val signed = Placing.start(PlacedContent.Signed(signature), ink, a4)
    private val written = Placing.start(PlacedContent.Written("Paid", unitWidth = 2f, unitHeight = 1.25f), ink, a4)

    private fun assertOnPage(placing: Placing) {
        assertTrue("$placing", placing.left >= 0f && placing.top >= 0f)
        assertTrue("$placing", placing.left + placing.width <= 1.0001f && placing.top + placing.height(a4) <= 1.0001f)
    }

    @Test
    fun `a signature starts in the middle of the lower part and keeps its shape`() {
        assertEquals(0.5f, signed.left + signed.width / 2, 1e-4f)
        assertEquals(0.72f, signed.top + signed.height(a4) / 2, 1e-4f)
        // Width and height in the same unit: three times as wide as it is high.
        assertEquals(3f, signed.width * a4 / signed.height(a4), 1e-4f)
    }

    @Test
    fun `it can be moved anywhere but never off the page`() {
        assertEquals(signed.left + 0.1f, signed.moved(0.1f, 0f, a4).left, 1e-5f)
        for ((dx, dy) in listOf(5f to 5f, -5f to -5f, 5f to -5f)) assertOnPage(signed.moved(dx, dy, a4))
    }

    @Test
    fun `it grows around its middle up to the page and shrinks down to a limit`() {
        val larger = signed.scaled(1.5f, a4)
        assertEquals(signed.left + signed.width / 2, larger.left + larger.width / 2, 1e-4f)
        assertEquals(signed.top + signed.height(a4) / 2, larger.top + larger.height(a4) / 2, 1e-4f)

        val tall = Placing.start(PlacedContent.Signed(signature.copy(aspect = 0.2f)), ink, a4).scaled(100f, a4)
        assertOnPage(tall)
        assertEquals("as high as the page", 1f, tall.height(a4), 1e-4f)
        assertOnPage(signed.scaled(100f, a4))
        assertTrue(signed.scaled(0.0001f, a4).width >= 0.05f)
    }

    @Test
    fun `a placed signature is pen strokes at its place`() {
        val strokes = signed.toMarkup(a4)

        assertEquals(listOf(MarkupTool.PEN, MarkupTool.PEN), strokes.map { it.tool })
        assertEquals(PagePoint(signed.left, signed.top), strokes[0].points.first())
        assertEquals(signed.left + signed.width, strokes[0].points.last().x, 1e-5f)
        assertEquals(signed.top + signed.height(a4), strokes[0].points.last().y, 1e-5f)
        assertTrue(strokes.all { it.color == ink && it.width > 0f })
    }

    @Test
    fun `placed text keeps its letters' size when it is changed`() {
        val longer = written.withContent(PlacedContent.Written("Paid in full", 6f, 1.25f), a4)

        assertEquals(written.toMarkup(a4).single().width, longer.toMarkup(a4).single().width, 1e-5f)
        assertEquals("Paid in full", longer.toMarkup(a4).single().text)
        assertOnPage(longer)
    }

    @Test
    fun `text too long for the page is made to fit`() {
        assertOnPage(Placing.start(PlacedContent.Written("x".repeat(200), 100f, 1.25f), ink, a4))
    }

    @Test
    fun `text and blackouts turn with the page`() {
        val blackout = MarkupStroke(MarkupTool.BLACKOUT, MarkupPalette.BLACKOUT, 0f, listOf(PagePoint(0.1f, 0.2f), PagePoint(0.4f, 0.3f)))
        val (text, box) = MarkupGeometry.turn(written.toMarkup(a4) + blackout, 1, pageWidth = 210f, pageHeight = 297f)

        // Read from top to bottom after a clockwise quarter turn.
        assertEquals(text.points[0].x, text.points[1].x, 1e-5f)
        assertTrue(text.points[1].y > text.points[0].y)
        assertEquals(listOf(PagePoint(0.8f, 0.1f), PagePoint(0.7f, 0.4f)).toString(), box.points.map { PagePoint(round(it.x), round(it.y)) }.toString())
        assertEquals("letters keep their size", written.toMarkup(a4).single().width * 210f, text.width * 297f, 1e-3f)
    }

    @Test
    fun `text and blackouts are stored and change what the page says`() {
        val blackout = MarkupStroke(MarkupTool.BLACKOUT, MarkupPalette.BLACKOUT, 0f, listOf(PagePoint(0.1f, 0.2f), PagePoint(0.4f, 0.3f)))
        val edit = PageEdit(markup = written.toMarkup(a4) + blackout)

        assertEquals(edit, PageEdit.decodeOrNull(PageEdit.encode(edit)))
        assertTrue(edit.markup.all(MarkupGeometry::changesText))
        assertTrue(MarkupGeometry.hasBlackout(edit.markup))
        assertFalse(signed.toMarkup(a4).any(MarkupGeometry::changesText))
        assertFalse(MarkupGeometry.hasBlackout(written.toMarkup(a4)))
    }

    private fun round(value: Float): Float = Math.round(value * 1000) / 1000f
}
