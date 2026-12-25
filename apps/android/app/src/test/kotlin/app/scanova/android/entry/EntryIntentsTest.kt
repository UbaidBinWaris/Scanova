package app.scanova.android.entry

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryIntentsTest {
    private fun accepts(scheme: String?, authority: String?) = EntryIntents.isForeignContent(scheme, authority, "app.scanova.android")

    @Test
    fun `files another app offers are accepted`() {
        assertTrue(accepts("content", "com.whatsapp.provider.media"))
        assertTrue(accepts("CONTENT", "media"))
        assertTrue(accepts("content", "app.scanova.androidlookalike"))
    }

    @Test
    fun `a path is refused, wherever it points`() {
        assertFalse(accepts("file", null))
        assertFalse(accepts("file", ""))
        assertFalse(accepts(null, "media"))
        assertFalse(accepts("content", null))
    }

    @Test
    fun `Scanova never reads its own files for someone else`() {
        assertFalse(accepts("content", "app.scanova.android"))
        assertFalse(accepts("content", "app.scanova.android.updates"))
        assertFalse(accepts("content", "10@app.scanova.android.updates"))
    }
}
