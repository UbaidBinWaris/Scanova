package app.scanova.feature.documents.files

import app.scanova.core.data.documents.MAX_TITLE_LENGTH
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeveralLogicTest {
    private val first = document("first", "Scan 1", captured = "2026-01-05T10:00:00Z", tags = listOf("home", "Tax"))
    private val second = document("second", "Scan 2", captured = "2026-02-05T10:00:00Z", tags = listOf("tax", "2026"))

    @Test
    fun `the tags they all have come first`() {
        assertEquals(
            listOf(SharedTag("Tax", onAll = true), SharedTag("2026", onAll = false), SharedTag("home", onAll = false)),
            sharedTags(listOf(first, second), Locale.ENGLISH),
        )
        assertTrue(sharedTags(emptyList()).isEmpty())
    }

    @Test
    fun `tags are added where they are missing and removed however they are written`() {
        val change = TagChange(add = listOf("2026"), remove = listOf("TAX"))
        assertEquals(
            mapOf("first" to listOf("home", "2026"), "second" to listOf("2026")),
            planTags(listOf(first, second), change),
        )
    }

    @Test
    fun `a document that would stay the same is left alone`() {
        assertEquals(mapOf("first" to listOf("home", "Tax", "2026")), planTags(listOf(first, second), TagChange(listOf("2026"), emptyList())))
        assertTrue(planTags(listOf(first, second), TagChange(listOf("TAX"), listOf("nothing"))).isEmpty())
    }

    @Test
    fun `one name is numbered from the oldest scan`() {
        // Picked newest first, as the list shows them.
        assertEquals(
            listOf(NewTitle("first", "Lease 1", "Scan 1"), NewTitle("second", "Lease 2", "Scan 2")),
            planTitles(listOf(second, first), RenameMode.NUMBER, "  Lease "),
        )
        val many = (1..12).map { document("d$it", captured = "2026-01-%02dT10:00:00Z".format(it)) }
        val titles = planTitles(many, RenameMode.NUMBER, "Lease").map { it.title }
        assertEquals("Lease 01", titles.first())
        assertEquals("Lease 12", titles.last())
        // Alone, it needs no number.
        assertEquals("Lease", planTitles(listOf(first), RenameMode.NUMBER, "Lease").single().title)
    }

    @Test
    fun `words in front keep each title`() {
        assertEquals(
            listOf("Taxes 2026 Scan 2", "Taxes 2026 Scan 1"),
            planTitles(listOf(second, first), RenameMode.PREFIX, "Taxes  2026").map { it.title },
        )
    }

    @Test
    fun `nothing typed renames nothing`() {
        assertTrue(planTitles(listOf(first, second), RenameMode.NUMBER, "  ").isEmpty())
    }

    @Test
    fun `titles fit, keep their number, and never end in half a character`() {
        val long = "x".repeat(MAX_TITLE_LENGTH - 3) + "😀😀"
        val titles = planTitles(listOf(first, second), RenameMode.NUMBER, long).map { it.title }
        assertTrue(titles.all { it.length <= MAX_TITLE_LENGTH })
        assertTrue(titles[0].endsWith(" 1"))
        assertFalse(titles.any { title -> title.dropLast(2).last().isHighSurrogate() })
        val prefixed = planTitles(listOf(first), RenameMode.PREFIX, "y".repeat(MAX_TITLE_LENGTH)).single().title
        assertEquals(MAX_TITLE_LENGTH, prefixed.length)
    }
}
