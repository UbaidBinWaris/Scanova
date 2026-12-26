package app.scanova.feature.documents.beside

import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import app.scanova.feature.documents.navigation.ViewerDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenBesideTest {

    private val saved = SavedStateHandle()
    private val beside = OpenBeside(saved)

    private fun destination(): ViewerDestination? = beside.opened.value?.let(beside::destination)

    @Test
    fun `nothing is open to begin with`() {
        assertNull(destination())
        assertFalse(beside.inSight)
    }

    @Test
    fun `a document moves on at the page that is being read, with the words it was found by`() {
        beside.open(ViewerDestination("rent", find = "deposit"))
        beside.onPageShown(4)
        assertEquals(ViewerDestination("rent", find = "deposit", page = 4), destination())
    }

    @Test
    fun `another document starts at its own page`() {
        beside.open(ViewerDestination("rent"))
        beside.onPageShown(4)
        beside.open(ViewerDestination("bill"))
        assertEquals(ViewerDestination("bill"), destination())
    }

    @Test
    fun `what is open survives the screen being made again`() {
        beside.open(ViewerDestination("rent", page = 2))
        assertEquals(ViewerDestination("rent", page = 2), OpenBeside(saved).let { it.destination(it.opened.value.orEmpty()) })
    }

    @Test
    fun `closing leaves nothing open`() {
        beside.open(ViewerDestination("rent"))
        beside.close()
        assertNull(destination())
    }

    @Test
    fun `a document left on another tab does not come along`() {
        beside.open(ViewerDestination("rent"))
        assertTrue(beside.inSight)
        beside.onHidden()
        assertFalse(beside.inSight)
        beside.onShown()
        assertTrue(beside.inSight)
    }

    @Test
    fun `a document that is being edited does`() {
        beside.open(ViewerDestination("rent"))
        beside.onWorkingOnIt()
        beside.onHidden()
        assertTrue(beside.inSight)
        // Back from the editor, then off to another tab.
        beside.onShown()
        beside.onHidden()
        assertFalse(beside.inSight)
    }

    @Test
    fun `the list is as wide as a phone, whatever the window`() {
        assertEquals(320.dp, listPaneWidth(760.dp))
        assertEquals(360.dp, listPaneWidth(1000.dp))
        assertEquals(420.dp, listPaneWidth(2000.dp))
    }
}
