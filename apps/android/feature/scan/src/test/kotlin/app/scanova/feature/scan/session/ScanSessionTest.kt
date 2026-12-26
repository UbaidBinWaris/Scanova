package app.scanova.feature.scan.session

import app.scanova.core.data.model.PageFilters
import app.scanova.feature.scan.render.PageLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanSessionTest {
    private val session = ScanSession()

    private fun page(id: String, mode: CameraMode = CameraMode.DOCUMENT) = DraftPage(
        id = id,
        mode = mode,
        outline = null,
        detectedOutline = null,
        look = PageLook(PageFilters.ENHANCED),
        captureWidth = 1200,
        captureHeight = 1600,
        quickThumbnail = null,
        finished = null,
    )

    @Test
    fun `a new scan opens in the mode it was asked for`() {
        assertEquals(CameraMode.BOOK, session.open(CameraMode.BOOK, adding = false))
    }

    @Test
    fun `adding pages goes on in the mode last used`() {
        session.open(CameraMode.DOCUMENT, adding = false)
        session.addOrReplace(page("a"))
        session.lastMode = CameraMode.WHITEBOARD
        assertEquals(CameraMode.WHITEBOARD, session.open(CameraMode.DOCUMENT, adding = true))
    }

    @Test
    fun `asked for from the home screen, the mode wins and the pages stay`() {
        session.open(CameraMode.DOCUMENT, adding = false)
        session.addOrReplace(page("a"))
        session.title = "Lease"
        assertEquals(CameraMode.ID_CARD, session.open(CameraMode.ID_CARD, adding = false))
        assertEquals(listOf("a"), session.pages.value.map { it.id })
        assertEquals("Lease", session.title)
        assertEquals(CameraMode.ID_CARD, session.open(CameraMode.DOCUMENT, adding = true))
    }

    @Test
    fun `a page is taken again in its own mode, and only that page`() {
        session.open(CameraMode.DOCUMENT, adding = false)
        session.addOrReplace(page("board", CameraMode.WHITEBOARD))
        session.replaceTargetId = "board"
        assertEquals(CameraMode.WHITEBOARD, session.open(CameraMode.DOCUMENT, adding = true))
        assertEquals("board", session.replaceTargetId)
        assertEquals(CameraMode.DOCUMENT, session.lastMode)
    }

    @Test
    fun `a scan asked for from the home screen never replaces a page`() {
        session.open(CameraMode.DOCUMENT, adding = false)
        session.addOrReplace(page("a"))
        session.replaceTargetId = "a"
        session.open(CameraMode.DOCUMENT, adding = false)
        assertNull(session.replaceTargetId)
        session.addOrReplace(page("b"))
        assertEquals(listOf("a", "b"), session.pages.value.map { it.id })
    }

    @Test
    fun `a finished scan leaves nothing to the next one`() {
        session.open(CameraMode.WHITEBOARD, adding = false)
        session.addOrReplace(page("a", CameraMode.WHITEBOARD))
        session.title = "Plan"
        assertEquals(listOf("a"), session.clear())
        assertNull(session.title)
        assertEquals(CameraMode.DOCUMENT, session.open(CameraMode.DOCUMENT, adding = true))
    }
}
