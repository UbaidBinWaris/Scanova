package app.scanova.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ButtonWidthsTest {

    @Test
    fun `buttons are equally wide when that is enough for each`() {
        assertEquals(listOf(145, 145), buttonWidths(listOf(80, 145), available = 300, gap = 10))
        assertEquals("one alone has it all", listOf(300), buttonWidths(listOf(80), available = 300, gap = 10))
    }

    @Test
    fun `a longer label takes from a shorter one`() {
        assertEquals(listOf(90, 200), buttonWidths(listOf(80, 190), available = 300, gap = 10))
    }

    @Test
    fun `they go below each other when a label would have to break`() {
        assertNull(buttonWidths(listOf(140, 160), available = 300, gap = 10))
        assertEquals("just enough", listOf(130, 160), buttonWidths(listOf(130, 160), available = 300, gap = 10))
    }
}
