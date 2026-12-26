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

    @Test
    fun `a reminder opens a document by its id and nothing else`() {
        assertTrue(EntryIntents.isDocumentId("0b0f8f3e-6c1f-4f0e-9a51-0d6f3c1c2b7a"))
        assertTrue(EntryIntents.isDocumentId("0B0F8F3E-6C1F-4F0E-9A51-0D6F3C1C2B7A"))
        for (text in listOf("", "1", "../../etc", "0b0f8f3e-6c1f-4f0e-9a51-0d6f3c1c2b7a/x", "0b0f8f3e6c1f4f0e9a510d6f3c1c2b7a")) {
            assertFalse(text, EntryIntents.isDocumentId(text))
        }
    }
}
