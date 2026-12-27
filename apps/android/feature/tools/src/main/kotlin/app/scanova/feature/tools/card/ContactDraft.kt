package app.scanova.feature.tools.card

import app.scanova.core.ml.insight.BusinessCard
import app.scanova.core.ml.insight.CardLine
import app.scanova.core.ml.insight.PhoneKind
import app.scanova.core.ml.text.PlacedWord

/** One detail of a contact as it is typed. */
internal enum class ContactField { NAME, JOB_TITLE, COMPANY, MOBILE, WORK_PHONE, FAX, EMAIL, WEBSITE, ADDRESS }

internal data class ContactEntry(val field: ContactField, val value: String)

/** A contact on its way to the phone's contacts app: what was read on the card, corrected by the person. Pure Kotlin. */
internal object ContactDraft {
    /** What nearly every contact has: these have a place to type even when the card did not say. */
    private val ALWAYS = listOf(ContactField.NAME, ContactField.COMPANY, ContactField.JOB_TITLE, ContactField.EMAIL)

    fun of(card: BusinessCard): List<ContactEntry> = buildList {
        add(ContactEntry(ContactField.NAME, card.name.orEmpty()))
        add(ContactEntry(ContactField.JOB_TITLE, card.jobTitle.orEmpty()))
        add(ContactEntry(ContactField.COMPANY, card.company.orEmpty()))
        // A fax number is on many cards and wanted by few: last of the numbers.
        card.phones.sortedBy { it.kind }.mapTo(this) { ContactEntry(it.kind.field, it.number) }
        if (card.phones.isEmpty()) add(ContactEntry(ContactField.MOBILE, ""))
        card.emails.mapTo(this) { ContactEntry(ContactField.EMAIL, it) }
        card.websites.mapTo(this) { ContactEntry(ContactField.WEBSITE, it) }
        card.address?.let { add(ContactEntry(ContactField.ADDRESS, it)) }
        ALWAYS.filter { wanted -> none { it.field == wanted } }.mapTo(this) { ContactEntry(it, "") }
    }.sortedBy { it.field }

    /** The lines of a card's pages (front, and back when there is one) with the height of their letters. */
    fun lines(pages: List<List<List<PlacedWord>>>): List<CardLine> = pages.flatten()
        .filter { it.isNotEmpty() }
        .map { words -> CardLine(words.joinToString(" ") { it.text }, words.maxOf { it.height }) }

    /** Something to add to the contacts. */
    fun isUsable(entries: List<ContactEntry>): Boolean = entries.any { it.value.isNotBlank() }

    fun List<ContactEntry>.values(field: ContactField): List<String> = filter { it.field == field }.map { it.value.trim() }.filter { it.isNotEmpty() }

    // ── Kept while Android ends the app in the background ───────────────

    fun save(entries: List<ContactEntry>): ArrayList<String> = entries.mapTo(ArrayList()) { "${it.field.name}:${it.value}" }

    fun restore(saved: List<String>): List<ContactEntry> = saved.mapNotNull { line ->
        val field = ContactField.entries.firstOrNull { it.name == line.substringBefore(':') } ?: return@mapNotNull null
        ContactEntry(field, line.substringAfter(':'))
    }

    private val PhoneKind.field: ContactField
        get() = when (this) {
            PhoneKind.MOBILE -> ContactField.MOBILE
            PhoneKind.WORK -> ContactField.WORK_PHONE
            PhoneKind.FAX -> ContactField.FAX
        }
}
