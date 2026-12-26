package app.scanova.feature.scan.camera

import app.scanova.feature.scan.geometry.Quad
import app.scanova.feature.scan.session.CameraMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeGuidanceTest {

    private val found = Quad.inset(1.0, 1.0, 0.1)
    private val small = Quad.inset(1.0, 1.0, 0.35)

    @Test
    fun `book mode says how to hold the book, then to take the picture`() {
        val book = CameraUiState(mode = CameraMode.BOOK)
        assertEquals(Guidance.BOOK, book.guidance())
        assertEquals(Guidance.BOOK_READY, book.copy(outline = found).guidance())
        assertEquals(Guidance.HOLD_STEADY, book.copy(outline = found, autoCapture = true).guidance())
    }

    @Test
    fun `whiteboard mode never asks to move closer`() {
        val board = CameraUiState(mode = CameraMode.WHITEBOARD)
        assertEquals(Guidance.BOARD, board.guidance())
        assertEquals(Guidance.BOARD_READY, board.copy(outline = small).guidance())
        assertEquals(Guidance.HOLD_STEADY, board.copy(outline = small, autoCapture = true).guidance())
        // A page that small is far away.
        assertEquals(Guidance.MOVE_CLOSER, CameraUiState(outline = small).guidance())
    }
}
