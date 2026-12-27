package app.scanova.feature.tools.form

import androidx.compose.ui.geometry.Size
import app.scanova.core.data.forms.FormArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormZoomTest {
    private val page = Size(1000f, 1400f)
    private val viewport = Size(1000f, 900f)

    @Test
    fun `a small field is enlarged until it can be read`() {
        // 14 pixels high; 42 are wanted.
        assertEquals(3f, zoomToRead(FormArea(0.1f, 0.1f, 0.3f, 0.11f), page, viewport, readable = 42f), 0.01f)
    }

    @Test
    fun `a wide field is never cut off, and a large one never made smaller`() {
        assertEquals(1.25f, zoomToRead(FormArea(0.1f, 0.1f, 0.9f, 0.11f), page, viewport, readable = 42f), 0.01f)
        assertEquals(1f, zoomToRead(FormArea(0f, 0.1f, 1f, 0.5f), page, viewport, readable = 42f), 0.01f)
    }

    @Test
    fun `a field moves to the right so that its label is in sight`() {
        val area = FormArea(0.5f, 0.1f, 0.7f, 0.11f)
        val center = centerWithLabel(area, 2f, page, viewport)
        val halfScreen = 0.25f
        assertTrue("the whole field is in sight", center + halfScreen >= area.right && center - halfScreen <= area.left)
        assertTrue("more to its left than to its right", area.left - (center - halfScreen) > center + halfScreen - area.right)
    }
}
