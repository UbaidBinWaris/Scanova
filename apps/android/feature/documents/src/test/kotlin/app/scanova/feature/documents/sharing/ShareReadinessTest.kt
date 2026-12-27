package app.scanova.feature.documents.sharing

import app.scanova.core.data.model.SyncState
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareReadinessTest {

    @Test
    fun `documents that are all backed up can be shared at once`() {
        val library = listOf(document("a"), document("b"), document("c", SyncState.LOCAL_ONLY))
        assertEquals(ShareReadiness.Ready, shareReadiness(listOf("a", "b"), library))
    }

    @Test
    fun `a new scan and a change that is not on the server yet are waited for`() {
        val library = listOf(document("a"), document("b", SyncState.UPLOADING), document("c", changed = true))
        assertEquals(ShareReadiness.Waiting(done = 1, total = 3), shareReadiness(listOf("a", "b", "c"), library))
    }

    @Test
    fun `a document the server refused is named, because waiting does not help`() {
        val refused = document("b", SyncState.FAILED)
        val library = listOf(document("a", SyncState.LOCAL_ONLY), refused)
        assertEquals(ShareReadiness.Refused(refused), shareReadiness(listOf("a", "b"), library))
    }

    @Test
    fun `documents deleted meanwhile are left out, and none left is said`() {
        assertEquals(ShareReadiness.Ready, shareReadiness(listOf("a", "gone"), listOf(document("a"))))
        assertEquals(ShareReadiness.Gone, shareReadiness(listOf("gone"), listOf(document("a"))))
    }

    @Test
    fun `only backed up documents that are not in the folder yet are offered`() {
        val library = listOf(document("a"), document("b"), document("c", SyncState.LOCAL_ONLY), document("d", changed = true))
        val addable = addable(library, inFolder = setOf("b"))
        assertEquals(listOf("a"), addable.documents.map { it.id })
        assertEquals(2, addable.waiting)
    }
}
