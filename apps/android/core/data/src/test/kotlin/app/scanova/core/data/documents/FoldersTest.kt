package app.scanova.core.data.documents

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldersTest {

    @Test
    fun `a typed name becomes one tidy line`() {
        assertEquals("Taxes 2026", cleanFolderName("  Taxes \n 2026 "))
        assertEquals("", cleanFolderName(" \n "))
        assertEquals(MAX_FOLDER_LENGTH, cleanFolderName("a".repeat(200)).length)
    }

    @Test
    fun `names that differ only in case or in how an accent is written are one folder`() {
        assertTrue(isSameFolder("Taxes", " taxes"))
        assertTrue(isSameFolder("Caf\u00e9", "Cafe\u0301"))
        assertFalse(isSameFolder("Cafe", "Caf\u00e9"))
    }

    @Test
    fun `folders are listed once, A to Z`() {
        assertEquals(
            listOf("Bank", "Home", "Taxes"),
            distinctFolders(listOf("taxes", "Home", "", "Taxes", "Bank"), Locale.ENGLISH),
        )
    }
}
