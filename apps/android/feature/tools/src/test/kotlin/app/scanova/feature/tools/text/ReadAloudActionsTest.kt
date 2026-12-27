package app.scanova.feature.tools.text

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadAloudActionsTest {

    private fun state(status: ReadAloudStatus, index: Int, parts: Int = 3) =
        ReadAloudState(status, List(parts) { SpeechPart(section = 0, start = it, end = it + 1, spoken = "x") }, index)

    private fun ReadAloudState.offers(action: Long) = actions() and action != 0L

    @Test
    fun `offers to pause while the voice is heard, and to go on when it is not`() {
        for (status in listOf(ReadAloudStatus.STARTING, ReadAloudStatus.READING)) {
            assertEquals(true, state(status, 1).offers(PlaybackState.ACTION_PAUSE))
            assertEquals(false, state(status, 1).offers(PlaybackState.ACTION_PLAY))
        }
        assertEquals(false, state(ReadAloudStatus.PAUSED, 1).offers(PlaybackState.ACTION_PAUSE))
        assertEquals(true, state(ReadAloudStatus.PAUSED, 1).offers(PlaybackState.ACTION_PLAY))
    }

    @Test
    fun `offers to skip only where there is something`() {
        val skips = (0..2).map { index ->
            val state = state(ReadAloudStatus.READING, index)
            state.offers(PlaybackState.ACTION_SKIP_TO_PREVIOUS) to state.offers(PlaybackState.ACTION_SKIP_TO_NEXT)
        }
        assertEquals(listOf(false to true, true to true, true to false), skips)
        assertEquals(false, state(ReadAloudStatus.READING, index = 0, parts = 1).offers(PlaybackState.ACTION_SKIP_TO_NEXT))
    }

    @Test
    fun `a private document is read to the end with the folder locked, but not once it is paused`() {
        val over = ReadAloudStatus.entries.filter { state(it, 1).isOverWhenPaused(isLocked = true) }
        assertEquals(listOf(ReadAloudStatus.PAUSED), over)
        assertEquals(false, state(ReadAloudStatus.PAUSED, 1).isOverWhenPaused(isLocked = false))
    }
}
