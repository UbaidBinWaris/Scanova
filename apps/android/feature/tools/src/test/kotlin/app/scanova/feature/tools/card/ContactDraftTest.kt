package app.scanova.feature.tools.card

import app.scanova.core.ml.insight.BusinessCard
import app.scanova.core.ml.insight.CardPhone
import app.scanova.core.ml.insight.PhoneKind
import app.scanova.core.ml.text.PlacedWord
import app.scanova.feature.tools.card.ContactDraft.values
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactDraftTest {
    @Test
    fun `everything on the card has a field, in a fixed order`() {
        val card = BusinessCard(
            name = "Amara Okafor",
            company = "Lumen Studio",
            phones = listOf(CardPhone("+44 20 7946 0001", PhoneKind.FAX), CardPhone("+44 7700 900123", PhoneKind.MOBILE)),
            emails = listOf("amara@lumen.example", "hello@lumen.example"),
            websites = listOf("lumen.example"),
            address = "4 Mill Lane, Leeds",
        )
        val draft = ContactDraft.of(card)
        assertEquals(
            listOf(
                ContactField.NAME, ContactField.JOB_TITLE, ContactField.COMPANY, ContactField.MOBILE, ContactField.FAX,
                ContactField.EMAIL, ContactField.EMAIL, ContactField.WEBSITE, ContactField.ADDRESS,
            ),
            draft.map { it.field },
        )
        assertEquals(listOf("amara@lumen.example", "hello@lumen.example"), draft.values(ContactField.EMAIL))
    }

    @Test
    fun `a card nothing was read on still has places to type`() {
        val draft = ContactDraft.of(BusinessCard())
        assertEquals(
            listOf(ContactField.NAME, ContactField.JOB_TITLE, ContactField.COMPANY, ContactField.MOBILE, ContactField.EMAIL),
            draft.map { it.field },
        )
        assertFalse(ContactDraft.isUsable(draft))
        assertTrue(ContactDraft.isUsable(draft.map { if (it.field == ContactField.NAME) it.copy(value = "Amara") else it }))
    }

    @Test
    fun `an emptied field is left out`() {
        val entries = listOf(ContactEntry(ContactField.FAX, "  "), ContactEntry(ContactField.FAX, " 123 "))
        assertEquals(listOf("123"), entries.values(ContactField.FAX))
    }

    @Test
    fun `lines are as tall as their tallest word`() {
        fun word(text: String, height: Float) = PlacedWord(text, 0f, 0f, 0.1f, height)
        val lines = ContactDraft.lines(listOf(listOf(listOf(word("Amara", 0.05f), word("Okafor", 0.06f)), emptyList()), listOf(listOf(word("Back", 0.02f)))))
        assertEquals(listOf("Amara Okafor" to 0.06f, "Back" to 0.02f), lines.map { it.text to it.height })
    }

    @Test
    fun `what was typed survives the app being ended`() {
        val entries = listOf(ContactEntry(ContactField.WEBSITE, "https://lumen.example:8080/a"), ContactEntry(ContactField.ADDRESS, "4 Mill Lane\nLeeds"))
        assertEquals(entries, ContactDraft.restore(ContactDraft.save(entries)))
        assertEquals(emptyList<ContactEntry>(), ContactDraft.restore(listOf("NOPE:x", "")))
    }
}
