package app.scanova.feature.scan.editor

import app.scanova.core.data.model.MarkupTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorUiStateTest {

    private val text = Placing.start(PlacedContent.Written("Paid", unitWidth = 2f, unitHeight = 1.25f), 0xFF1A1C22L, 210f / 297f)

    @Test
    fun `a finger turns the pages until there is something to draw with`() {
        assertFalse("nothing open", EditorUiState().isDrawing)
        assertFalse("no tool chosen", EditorUiState(panel = EditorPanel.MARKUP).isDrawing)
        assertTrue(EditorUiState(panel = EditorPanel.MARKUP, markupTool = MarkupTool.PEN).isDrawing)
        assertTrue("moves the text", EditorUiState(panel = EditorPanel.MARKUP, placing = text).isDrawing)
    }

    @Test
    fun `a tool that was left chosen does not draw once its panel is closed`() {
        val elsewhere = listOf(null, EditorPanel.LOOK).map { EditorUiState(panel = it, markupTool = MarkupTool.PEN).isDrawing }
        assertEquals(listOf(false, false), elsewhere)
    }
}
