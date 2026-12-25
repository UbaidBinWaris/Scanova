package app.scanova.feature.tools.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {

    private fun spoken(vararg sections: String) = speechParts(sections.toList()).map { it.spoken }

    @Test
    fun `a sentence over several lines is read in one go`() {
        val text = "The tenant pays the rent on the first day of\nevery month. The deposit is returned within\nfourteen days."
        assertEquals(
            listOf(
                "The tenant pays the rent on the first day of every month.",
                "The deposit is returned within fourteen days.",
            ),
            spoken(text),
        )
    }

    @Test
    fun `headings and short rows are read one by one`() {
        val text = "Rental agreement\nTotal due\n\nThis agreement is made between the owner and the tenant."
        assertEquals(
            listOf("Rental agreement", "Total due", "This agreement is made between the owner and the tenant."),
            spoken(text),
        )
    }

    @Test
    fun `a name at the start of a line does not cut the sentence`() {
        val text = "This agreement is made between the owner and\nMaria Lopez, who lives at the address below."
        assertEquals(1, spoken(text).size)
    }

    @Test
    fun `a divided word is one word again`() {
        assertEquals(listOf("This is an example of it."), spoken("This is an exam-\nple of it."))
    }

    @Test
    fun `prices and small words after a stop do not end a sentence`() {
        assertEquals(listOf("It costs 3.50 for fruit, e.g. apples."), spoken("It costs 3.50 for fruit, e.g. apples."))
    }

    @Test
    fun `list numbers, titles and initials stay with what follows`() {
        assertEquals(
            listOf("1. The rent is payable monthly.", "12. Either party may give notice."),
            spoken("1. The rent is payable monthly.\n12. Either party may give notice."),
        )
        assertEquals(listOf("Signed by Dr. Lee and J. Smith.", "Thank you."), spoken("Signed by Dr. Lee and J. Smith. Thank you."))
    }

    @Test
    fun `lines without anything to say are skipped`() {
        assertEquals(listOf("Name"), spoken("Name\n______\n* * *"))
        assertEquals(emptyList<String>(), spoken("", "\n\n"))
    }

    @Test
    fun `the marked characters are the ones being read`() {
        val sections = listOf("First page.", "Second page starts. It ends\nhere.")
        val parts = speechParts(sections)
        assertEquals(listOf(0, 1, 1), parts.map { it.section })
        assertEquals("It ends\nhere.", sections[1].substring(parts[2].start, parts[2].end))
    }

    @Test
    fun `a very long text without stops is cut between words`() {
        val text = List(600) { "word" }.joinToString(" ")
        val parts = speechParts(listOf(text))
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.spoken.length <= 1_000 })
        assertEquals(text, parts.joinToString(" ") { it.spoken })
    }
}
