package app.scanova.feature.scan.intake

import app.scanova.core.data.model.PageFilters
import app.scanova.feature.scan.filter.FilterCatalogue
import app.scanova.feature.scan.render.PageLook
import app.scanova.feature.scan.session.CameraMode
import app.scanova.feature.scan.session.DraftPage
import org.junit.Assert.assertEquals
import org.junit.Test

class NewPageLookTest {

    private fun page(mode: CameraMode, filter: String) = DraftPage(
        id = "$mode-$filter",
        mode = mode,
        outline = null,
        detectedOutline = null,
        look = PageLook(filter),
        captureWidth = 100,
        captureHeight = 100,
        finished = null,
    )

    @Test
    fun `a whiteboard starts with its own look, a page with the chosen default`() {
        assertEquals(FilterCatalogue.WHITEBOARD, NewPageLook.defaultFilter(CameraMode.WHITEBOARD, "no_shadow"))
        assertEquals("no_shadow", NewPageLook.defaultFilter(CameraMode.DOCUMENT, "no_shadow"))
        assertEquals(PageLook(FilterCatalogue.WHITEBOARD), NewPageLook.choose(true, FilterCatalogue.WHITEBOARD, previous = null))
        assertEquals(PageLook(PageFilters.ORIGINAL), NewPageLook.choose(false, FilterCatalogue.WHITEBOARD, previous = null))
    }

    @Test
    fun `pages follow pages and whiteboards follow whiteboards`() {
        val scan = listOf(
            page(CameraMode.DOCUMENT, "warm"),
            page(CameraMode.WHITEBOARD, "whiteboard"),
        )
        assertEquals(PageLook("warm"), NewPageLook.previous(CameraMode.DOCUMENT, scan))
        assertEquals(PageLook("whiteboard"), NewPageLook.previous(CameraMode.WHITEBOARD, scan))
        assertEquals(null, NewPageLook.previous(CameraMode.WHITEBOARD, scan.take(1)))
    }

    @Test
    fun `auto-enhance off keeps the original look`() {
        val previous = PageLook(PageFilters.ENHANCED, strength = 0.5f)
        assertEquals(PageLook(PageFilters.ORIGINAL), NewPageLook.choose(autoEnhance = false, defaultFilter = PageFilters.ENHANCED, previous = previous))
    }

    @Test
    fun `a new page follows the look of the page before it`() {
        val previous = PageLook(PageFilters.ENHANCED, strength = 0.6f, brightness = 0.1f)
        assertEquals(previous, NewPageLook.choose(autoEnhance = true, defaultFilter = PageFilters.ENHANCED, previous = previous))
    }

    @Test
    fun `the first page, or one after an unfiltered page, gets the default filter`() {
        assertEquals(PageLook(PageFilters.ENHANCED), NewPageLook.choose(autoEnhance = true, defaultFilter = PageFilters.ENHANCED, previous = null))
        assertEquals(
            PageLook(PageFilters.ENHANCED),
            NewPageLook.choose(autoEnhance = true, defaultFilter = PageFilters.ENHANCED, previous = PageLook(PageFilters.ORIGINAL)),
        )
    }

    @Test
    fun `an unknown or original default filter falls back to the enhanced look`() {
        assertEquals(PageLook(PageFilters.ENHANCED), NewPageLook.choose(autoEnhance = true, defaultFilter = "no-such-filter", previous = null))
        assertEquals(PageLook(PageFilters.ENHANCED), NewPageLook.choose(autoEnhance = true, defaultFilter = PageFilters.ORIGINAL, previous = null))
        assertEquals(PageLook(PageFilters.ENHANCED), NewPageLook.choose(autoEnhance = true, defaultFilter = null, previous = null))
    }
}
