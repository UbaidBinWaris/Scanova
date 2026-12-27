package app.scanova.feature.tools.card

import android.content.ContentValues
import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Intents.Insert
import android.provider.ContactsContract.RawContacts
import app.scanova.feature.tools.card.ContactDraft.values

/**
 * Hands a contact to the phone's contacts app, which shows it filled in and
 * saves it when the person says so. Scanova needs no access to the contacts.
 */
internal object ContactIntents {
    fun add(entries: List<ContactEntry>): Intent = Intent(Insert.ACTION).apply {
        type = RawContacts.CONTENT_TYPE
        // Back to Scanova once it is saved, with word that it was.
        putExtra("finishActivityOnSaveCompleted", true)
        entries.values(ContactField.NAME).firstOrNull()?.let { putExtra(Insert.NAME, it) }
        entries.values(ContactField.COMPANY).firstOrNull()?.let { putExtra(Insert.COMPANY, it) }
        entries.values(ContactField.JOB_TITLE).firstOrNull()?.let { putExtra(Insert.JOB_TITLE, it) }
        entries.values(ContactField.ADDRESS).firstOrNull()?.let {
            putExtra(Insert.POSTAL, it)
            putExtra(Insert.POSTAL_TYPE, StructuredPostal.TYPE_WORK)
        }

        val phones = PHONE_TYPES.flatMap { (field, type) -> entries.values(field).map { it to type } }
        val emails = entries.values(ContactField.EMAIL)
        PHONE_EXTRAS.zip(phones).forEach { (keys, phone) ->
            putExtra(keys.first, phone.first)
            putExtra(keys.second, phone.second)
        }
        EMAIL_EXTRAS.zip(emails).forEach { (keys, email) ->
            putExtra(keys.first, email)
            putExtra(keys.second, Email.TYPE_WORK)
        }
        // What there is no key of its own for.
        val more = ArrayList<ContentValues>()
        phones.drop(PHONE_EXTRAS.size).mapTo(more) { (number, type) ->
            row(Phone.CONTENT_ITEM_TYPE, Phone.NUMBER, number).apply { put(Phone.TYPE, type) }
        }
        emails.drop(EMAIL_EXTRAS.size).mapTo(more) { row(Email.CONTENT_ITEM_TYPE, Email.ADDRESS, it) }
        entries.values(ContactField.WEBSITE).mapTo(more) { row(Website.CONTENT_ITEM_TYPE, Website.URL, it) }
        if (more.isNotEmpty()) putParcelableArrayListExtra(Insert.DATA, more)
    }

    private fun row(type: String, column: String, value: String) = ContentValues().apply {
        put(Data.MIMETYPE, type)
        put(column, value)
    }

    private val PHONE_TYPES = listOf(
        ContactField.MOBILE to Phone.TYPE_WORK_MOBILE,
        ContactField.WORK_PHONE to Phone.TYPE_WORK,
        ContactField.FAX to Phone.TYPE_FAX_WORK,
    )
    private val PHONE_EXTRAS = listOf(
        Insert.PHONE to Insert.PHONE_TYPE,
        Insert.SECONDARY_PHONE to Insert.SECONDARY_PHONE_TYPE,
        Insert.TERTIARY_PHONE to Insert.TERTIARY_PHONE_TYPE,
    )
    private val EMAIL_EXTRAS = listOf(
        Insert.EMAIL to Insert.EMAIL_TYPE,
        Insert.SECONDARY_EMAIL to Insert.SECONDARY_EMAIL_TYPE,
        Insert.TERTIARY_EMAIL to Insert.TERTIARY_EMAIL_TYPE,
    )
}
