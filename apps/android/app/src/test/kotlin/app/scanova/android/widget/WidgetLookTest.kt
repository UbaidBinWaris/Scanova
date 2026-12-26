package app.scanova.android.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLookTest {
    private fun look(width: Int, height: Int) = WidgetLook.of(width.toFloat(), height.toFloat())

    @Test
    fun `one cell holds the Scan button`() {
        assertEquals(WidgetLook(WidgetShape.BUTTON, showsLabels = true), look(74, 102))
        assertEquals(WidgetLook(WidgetShape.BUTTON, showsLabels = false), look(48, 48))
        // Wider, but not yet wide enough for four.
        assertEquals(WidgetShape.BUTTON, look(170, 80).shape)
    }

    @Test
    fun `a row of cells holds all four`() {
        assertEquals(WidgetLook(WidgetShape.ROW, showsLabels = true), look(330, 102))
        assertEquals(WidgetLook(WidgetShape.ROW, showsLabels = false), look(250, 56))
        assertEquals(WidgetShape.ROW, look(640, 110).shape)
    }

    @Test
    fun `two rows of cells put Scan across the top`() {
        assertEquals(WidgetLook(WidgetShape.PANEL, showsLabels = true), look(330, 210))
        assertEquals(WidgetLook(WidgetShape.PANEL, showsLabels = false), look(180, 122))
    }

    @Test
    fun `before the home screen tells the size, everything is shown`() {
        assertEquals(WidgetLook(WidgetShape.ROW, showsLabels = true), look(0, 0))
    }

    @Test
    fun `buttons are never smaller than a finger needs`() {
        for (width in 48..700 step 4) {
            // A row of cells is at least 64 dp high on every home screen in use.
            for (height in 64..400 step 4) {
                val (buttonWidth, buttonHeight) = when (look(width, height).shape) {
                    WidgetShape.BUTTON -> width to height
                    WidgetShape.ROW -> (width - 5 * 8) / 4 to height - 2 * 8
                    WidgetShape.PANEL -> (width - 4 * 8) / 3 to (height - 3 * 8) / 2
                }
                assertTrue("$width × $height", buttonWidth >= 48 && buttonHeight >= 48)
            }
        }
    }
}
