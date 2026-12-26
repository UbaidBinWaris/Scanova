package app.scanova.core.data.export

import org.junit.Assert.assertEquals
import org.junit.Test

// archive-names.test.ts has the same examples: the phone and the server name files alike.
class ArchiveNamesTest {

    @Test
    fun `titles become names every computer accepts`() {
        val examples = mapOf(
            "Lease/2026: (signed)?" to "Lease 2026 (signed)",
            "  ..Invoice..  " to "Invoice",
            "../../etc/passwd" to "etc passwd",
            "Line\nbreak\tand  spaces" to "Line break and spaces",
            "invoice\u202Efdp.exe" to "invoice fdp.exe",
            "Miete 🏠 für März" to "Miete 🏠 für März",
            "CON" to "_CON",
            "com1.2026" to "_com1.2026",
            "Contract" to "Contract",
        )
        for ((title, expected) in examples) assertEquals(title, expected, safeName(title, "Document"))
    }

    @Test
    fun `a title with nothing usable gets the fallback`() {
        for (title in listOf("", "///", "...", " . ", "\uD800")) assertEquals("Document", safeName(title, "Document"))
    }

    @Test
    fun `long titles are shortened without cutting a character in half`() {
        assertEquals("x".repeat(100), safeName("x".repeat(300), "Document"))
        val house = safeName("🏠".repeat(80), "Document")
        assertEquals("🏠".repeat(50), house)
        assertEquals(200, house.toByteArray().size)
    }

    @Test
    fun `accents typed as two characters become one`() {
        assertEquals("M\u00E4rz", safeName("Ma\u0308rz", "Document"))
    }

    @Test
    fun `documents go into folders and never get a path twice`() {
        val names = ArchiveNames(listOf("Documents.csv"))
        assertEquals("Receipt.pdf", names.pdf("", "Receipt"))
        assertEquals("receipt (2).pdf", names.pdf("", "receipt"))
        assertEquals("Taxes/Receipt.pdf", names.pdf("Taxes", "Receipt"))
        assertEquals("Taxes/Receipt (2).pdf", names.pdf("Taxes", "Receipt?"))
        assertEquals("Taxes/Receipt (3).pdf", names.pdf("Taxes", "Receipt"))
    }

    @Test
    fun `folders stay apart that would become one on other computers`() {
        val names = ArchiveNames(listOf("Documents.csv"))
        assertEquals("Taxes/A.pdf", names.pdf("Taxes", "A"))
        assertEquals("taxes (2)/A.pdf", names.pdf("taxes", "A"))
        assertEquals("A B/A.pdf", names.pdf("A/B", "A"))
        assertEquals("A B (2)/A.pdf", names.pdf("A:B", "A"))
        assertEquals("Taxes/B.pdf", names.pdf("Taxes", "B"))
    }

    @Test
    fun `the names the archive uses itself are left alone`() {
        assertEquals("Documents.csv (2)/A.pdf", ArchiveNames(listOf("Documents.csv")).pdf("Documents.csv", "A"))
    }
}
